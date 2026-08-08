from __future__ import annotations

import argparse
import csv
import json
import os
import threading
import time
from collections.abc import Mapping, Sequence
from dataclasses import replace
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Self

import requests

from benchmark.common.api import ControlPlane
from benchmark.common.artifacts import write_json_atomic
from benchmark.common.config import AuthConfig
from benchmark.tools.experiment_manifest import build_manifest, sanitize
from benchmark.tools.resource_sampler import sample_resources, validate_java_process

from .corpus import freeze_chunk_counts, load_manifest, verify_corpus
from .correctness import validate_with_storage
from .logs import aggregate_ingestion_logs, parse_log_files
from .matrix import DEFAULT_MATRIX, load_matrix
from .models import ExperimentGroup

TERMINAL = {"SUCCEEDED", "FAILED"}
JOB_FIELDS = (
    "id", "documentId", "status", "phase", "attemptCount", "progressCurrent", "progressTotal",
    "ingestVersion", "errorMessage", "createTime", "startedAt", "finishedAt", "updateTime",
)


class RunnerError(RuntimeError):
    pass


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _monotonic_duration_ms(started: float) -> int:
    return round((time.monotonic() - started) * 1000)


def _duration_since_utc(value: str) -> int:
    try:
        started = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except (TypeError, ValueError) as exc:
        raise RunnerError(f"invalid persisted submittedAtUtc: {value!r}") from exc
    return max(0, round((datetime.now(timezone.utc) - started).total_seconds() * 1000))


def _atomic_csv(path: Path, rows: Sequence[Mapping[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    with temporary.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=JOB_FIELDS, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)
    temporary.replace(path)


def _round_name(group_id: str, measured: bool, number: int) -> str:
    return f"{group_id}-{'r' if measured else 'warmup-'}{number}"


def _select_output(base: Path, run_name: str, rerun: bool) -> Path:
    direct = base / run_name
    if not direct.exists() or not rerun:
        return direct
    suffix = 1
    while (base / f"{run_name}-rerun-{suffix}").exists():
        suffix += 1
    return base / f"{run_name}-rerun-{suffix}"


def _valid_completed_round(path: Path) -> bool:
    correctness = path / "correctness.json"
    if not correctness.exists():
        return False
    try:
        payload = json.loads(correctness.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return False
    return bool(payload.get("passed") and payload.get("performanceIncluded"))


class ResourceCapture:
    def __init__(self, pid: int | None, output: Path, interval: float = 1.0) -> None:
        self.pid = pid
        self.output = output
        self.interval = interval
        self.rows: list[dict[str, Any]] = []
        self.stop_event = threading.Event()
        self.thread: threading.Thread | None = None

    def __enter__(self) -> Self:
        if self.pid is None:
            return self
        process = validate_java_process(self.pid)

        def capture() -> None:
            while not self.stop_event.is_set():
                try:
                    self.rows.append(sample_resources(process))
                except Exception as exc:  # noqa: BLE001 - sampler failure must never hide the benchmark result
                    self.rows.append({"timestampUtc": utc_now(), "pid": self.pid, "error": str(exc)})
                    break
                self.stop_event.wait(self.interval)

        self.thread = threading.Thread(target=capture, name="ingestion-resource-sampler", daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *_: object) -> None:
        self.stop_event.set()
        if self.thread:
            self.thread.join(timeout=max(2.0, self.interval * 2))
        fields = ["timestampUtc", "pid", "processCpuPercent", "systemCpuPercent", "rssBytes", "vmsBytes",
                  "threadCount", "handleCount", "systemMemoryTotalBytes", "systemMemoryAvailableBytes",
                  "systemMemoryPercent", "error"]
        temporary = self.output.with_suffix(".csv.tmp")
        self.output.parent.mkdir(parents=True, exist_ok=True)
        with temporary.open("w", encoding="utf-8-sig", newline="") as stream:
            writer = csv.DictWriter(stream, fieldnames=fields, extrasaction="ignore")
            writer.writeheader()
            writer.writerows(self.rows)
        temporary.replace(self.output)


class IngestionRoundRunner:
    def __init__(self, client: ControlPlane, *, poll_interval: float = 1.0,
                 timeout_seconds: float = 7200.0) -> None:
        self.client = client
        self.poll_interval = poll_interval
        self.timeout_seconds = timeout_seconds

    def _poll(self, batch_result: Mapping[str, Any], output_dir: Path) -> list[dict[str, Any]]:
        job_ids = [str((item.get("job") or {}).get("id")) for item in batch_result.get("results") or []
                   if isinstance(item, Mapping) and (item.get("job") or {}).get("id")]
        if len(job_ids) != int(batch_result.get("submittedCount") or 0):
            raise RunnerError("batch result does not contain exactly one job id per submitted document")
        deadline = time.monotonic() + self.timeout_seconds
        jobs: dict[str, dict[str, Any]] = {}
        while True:
            for job_id in job_ids:
                if jobs.get(job_id, {}).get("status") in TERMINAL:
                    continue
                jobs[job_id] = dict(self.client.get_ingest_job(job_id))
            ordered = [jobs[job_id] for job_id in job_ids]
            write_json_atomic(output_dir / "jobs.json", ordered)
            _atomic_csv(output_dir / "jobs.csv", ordered)
            if all(job.get("status") in TERMINAL for job in ordered):
                return ordered
            if time.monotonic() >= deadline:
                unresolved = [job.get("id") for job in ordered if job.get("status") not in TERMINAL]
                raise RunnerError(f"ingestion polling timed out; unresolved job ids: {unresolved}")
            time.sleep(self.poll_interval)

    def _wait_for_log_summary(self, log_paths: Sequence[Path], batch_result: Mapping[str, Any],
                              jobs: Sequence[Mapping[str, Any]], runner_duration_ms: int,
                              wait_seconds: float = 8.0) -> dict[str, Any]:
        deadline = time.monotonic() + wait_seconds
        report: dict[str, Any] = {}
        while True:
            existing = [path for path in log_paths if path.exists()]
            records, errors = parse_log_files(existing)
            report = aggregate_ingestion_logs(records, batch_result, runner_duration_ms=runner_duration_ms, jobs=jobs)
            report["parseErrors"] = errors
            if report.get("batch") is not None or time.monotonic() >= deadline:
                if errors:
                    report["crossCheckPassed"] = False
                return report
            time.sleep(0.5)

    def run(self, group: ExperimentGroup, manifest_path: Path, output_dir: Path, *,
            knowledge_base_id: int, measured: bool, round_number: int,
            repo: Path, backend_pid: int | None = None, log_paths: Sequence[Path] = (),
            calibration: bool = False, allow_retries: bool = False,
            resume: bool = True) -> dict[str, Any]:
        corpus = verify_corpus(manifest_path)
        output_dir.mkdir(parents=True, exist_ok=True)
        experiment_id = _round_name(group.id, measured, round_number)
        storage_environment = {key: os.getenv(key) for key in (
            "BENCHMARK_MYSQL_URL", "BENCHMARK_MYSQL_USERNAME", "BENCHMARK_MYSQL_PASSWORD",
            "BENCHMARK_REDIS_DATABASE", "BENCHMARK_PGVECTOR_HOST", "BENCHMARK_PGVECTOR_PORT",
            "BENCHMARK_PGVECTOR_DATABASE", "BENCHMARK_PGVECTOR_USER", "BENCHMARK_PGVECTOR_PASSWORD",
            "BENCHMARK_PGVECTOR_TABLE", "BENCHMARK_ELASTICSEARCH_URL", "BENCHMARK_ELASTICSEARCH_INDEX",
            "BENCHMARK_UPLOAD_LOCATION",
        )}
        manifest = build_manifest(repo, {
            "experimentId": experiment_id, "scenario": "document-ingestion", "measured": measured,
            "round": round_number, "group": group.to_dict(), "corpus": corpus.to_dict(),
            "formalEligible": measured and not calibration and "non-formal-smoke" not in group.tags,
            "baseUrl": self.client.base_url, "backendPid": backend_pid,
            "storageTargets": storage_environment, "backendLogs": [str(path) for path in log_paths],
        })
        write_json_atomic(output_dir / "manifest.json", manifest)
        batch_path = output_dir / "batch-result.json"
        if batch_path.exists() and resume:
            batch_result = json.loads(batch_path.read_text(encoding="utf-8"))
        else:
            uploads = []
            for corpus_file in corpus.files:
                source = dict(self.client.upload_document(knowledge_base_id, manifest_path.parent / corpus_file.name))
                uploads.append({"fileName": corpus_file.name, "documentId": str(source["id"]), "sourceDocument": source})
            submitted_at = utc_now()
            raw_batch = dict(self.client.batch_ingest([item["documentId"] for item in uploads]))
            raw_batch.update({"experimentId": experiment_id, "submittedAtUtc": submitted_at, "documents": uploads})
            batch_result = raw_batch
            # This is intentionally the first post-submit write: a crash can resume by job ID.
            write_json_atomic(batch_path, sanitize(batch_result))

        with ResourceCapture(backend_pid, output_dir / "resources.csv"):
            try:
                jobs = self._poll(batch_result, output_dir)
            except BaseException as exc:
                write_json_atomic(output_dir / "interruption.json", {
                    "atUtc": utc_now(), "type": type(exc).__name__, "message": sanitize(str(exc)),
                    "resumable": batch_path.exists(),
                })
                raise
        runner_duration_ms = _duration_since_utc(str(batch_result.get("submittedAtUtc")))
        batch_result = dict(batch_result)
        batch_result.update({"terminalAtUtc": utc_now(), "runnerDurationMs": runner_duration_ms})
        write_json_atomic(batch_path, sanitize(batch_result))
        log_summary = self._wait_for_log_summary(log_paths, batch_result, jobs, runner_duration_ms)
        write_json_atomic(output_dir / "ingestion-log-summary.json", log_summary)
        backend_duration = (log_summary.get("batch") or {}).get("totalDurationMs")
        batch_result["runnerObservedDurationMs"] = runner_duration_ms
        batch_result["wallClockDurationMs"] = int(backend_duration) if backend_duration is not None else runner_duration_ms
        write_json_atomic(batch_path, sanitize(batch_result))

        documents = batch_result.get("documents") or []
        file_by_document = {str(item["documentId"]): str(item["fileName"]) for item in documents}
        if calibration:
            chunks_by_job = {str(item.get("jobId")): int(item.get("chunkCount") or 0)
                             for item in log_summary.get("documents") or []}
            counts: dict[str, int] = {}
            for job in jobs:
                file_name = file_by_document.get(str(job.get("documentId")))
                if file_name:
                    counts[file_name] = chunks_by_job.get(str(job.get("id")), 0)
            frozen = freeze_chunk_counts(manifest_path, counts)
            corpus = frozen
            write_json_atomic(output_dir / "calibration.json", {
                "calibratedAtUtc": utc_now(), "counts": counts,
                "expectedTotalChunks": frozen.expected_total_chunks,
            })
        if corpus.expected_total_chunks is None:
            raise RunnerError("corpus chunk counts are not frozen; run a calibration warm-up first")
        expected_by_document = {
            document_id: next(item.expected_chunk_count for item in corpus.files if item.name == file_name)
            for document_id, file_name in file_by_document.items()
        }
        write_json_atomic(output_dir / "expected-chunks.json", expected_by_document)
        correctness = validate_with_storage(
            batch_result, expected_by_document, elasticsearch_enabled=group.elasticsearch_enabled,
            log_summary=log_summary, allow_retries=allow_retries,
        )
        write_json_atomic(output_dir / "correctness.json", correctness.to_dict())
        return {"experimentId": experiment_id, "outputDir": str(output_dir),
                "passed": correctness.passed, "measured": measured,
                "wallClockDurationMs": batch_result["wallClockDurationMs"],
                "runnerObservedDurationMs": runner_duration_ms}


def run_group(*, group: ExperimentGroup, manifest_path: Path, output_root: Path,
              knowledge_base_id: int, base_url: str, repo: Path, rerun: bool,
              backend_pid: int | None, log_paths: Sequence[Path], poll_interval: float,
              timeout_seconds: float, connect_timeout: float, read_timeout: float,
              calibrate_on_warmup: bool) -> list[dict[str, Any]]:
    if group.model_mode == "real":
        provider = os.getenv("BENCHMARK_REAL_EMBEDDING_PROVIDER", "")
        model = os.getenv("BENCHMARK_REAL_EMBEDDING_MODEL", "")
        if not provider or not model or "configured-at-run-time" in {provider, model}:
            raise RunnerError("real-provider groups require explicit BENCHMARK_REAL_EMBEDDING_PROVIDER and MODEL")
        if os.getenv("BENCHMARK_MOCK_ENABLED", "true").lower() not in {"0", "false", "no"}:
            raise RunnerError("real-provider groups require BENCHMARK_MOCK_ENABLED=false")
        if not os.getenv("BENCHMARK_REAL_EMBEDDING_API_KEY") or not os.getenv("BENCHMARK_REAL_EMBEDDING_BASE_URL"):
            raise RunnerError("real-provider groups require explicit API key and base URL environment variables")
        group = replace(group, provider=provider, model=model)
    session = requests.Session()
    client = ControlPlane(session, base_url, AuthConfig.from_env(admin=True),
                          timeout=(connect_timeout, read_timeout), experiment_id=group.id)
    client.login()
    runner = IngestionRoundRunner(client, poll_interval=poll_interval, timeout_seconds=timeout_seconds)
    results: list[dict[str, Any]] = []
    rounds = [(False, index) for index in range(1, group.warmup_rounds + 1)] + [
        (True, index) for index in range(1, group.measured_rounds + 1)
    ]
    for measured, number in rounds:
        run_name = _round_name(group.id, measured, number)
        direct = output_root / run_name
        if direct.exists() and _valid_completed_round(direct) and not rerun:
            results.append({"experimentId": run_name, "outputDir": str(direct), "skipped": True})
            continue
        if (direct / "correctness.json").exists() and not rerun:
            raise RunnerError(f"completed invalid round is preserved at {direct}; use --rerun")
        if direct.exists() and not rerun and not (direct / "batch-result.json").exists():
            raise RunnerError(f"incomplete non-resumable round exists at {direct}; use --rerun")
        output = _select_output(output_root, run_name, rerun)
        calibration = calibrate_on_warmup and not measured and load_manifest(manifest_path).expected_total_chunks is None
        results.append(runner.run(group, manifest_path, output, knowledge_base_id=knowledge_base_id,
                                  measured=measured, round_number=number, repo=repo,
                                  backend_pid=backend_pid, log_paths=log_paths, calibration=calibration,
                                  resume=not rerun))
    return results


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run ingestion benchmark rounds against an already-started backend")
    parser.add_argument("--matrix", type=Path, default=DEFAULT_MATRIX)
    parser.add_argument("--group", required=True)
    parser.add_argument("--corpus-manifest", type=Path, required=True)
    parser.add_argument("--output-root", type=Path, required=True)
    parser.add_argument("--knowledge-base-id", type=int, required=True)
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--repo", type=Path, default=Path.cwd())
    parser.add_argument("--backend-pid", type=int)
    parser.add_argument("--backend-log", type=Path, action="append", default=[])
    parser.add_argument("--poll-interval", type=float, default=1.0)
    parser.add_argument("--timeout-seconds", type=float, default=7200.0)
    parser.add_argument("--connect-timeout", type=float, default=5.0)
    parser.add_argument("--read-timeout", type=float, default=30.0)
    parser.add_argument("--rerun", action="store_true")
    parser.add_argument("--calibrate-on-warmup", action="store_true")
    args = parser.parse_args(argv)
    group = load_matrix(args.matrix).group(args.group)
    results = run_group(group=group, manifest_path=args.corpus_manifest.resolve(),
                        output_root=args.output_root.resolve(), knowledge_base_id=args.knowledge_base_id,
                        base_url=args.base_url, repo=args.repo.resolve(), rerun=args.rerun,
                        backend_pid=args.backend_pid, log_paths=args.backend_log,
                        poll_interval=args.poll_interval, timeout_seconds=args.timeout_seconds,
                        connect_timeout=args.connect_timeout, read_timeout=args.read_timeout,
                        calibrate_on_warmup=args.calibrate_on_warmup)
    write_json_atomic(args.output_root / f"{group.id}-group-result.json", results)
    return 0 if all(item.get("passed", True) for item in results) else 2


if __name__ == "__main__":
    raise SystemExit(main())
