from __future__ import annotations

import argparse
import json
import re
from collections.abc import Iterable, Mapping, Sequence
from pathlib import Path
from typing import Any

from benchmark.common.artifacts import write_json_atomic

DOCUMENT_MARKER = "文档入库指标:"
BATCH_MARKER = "文档批量索引指标:"
_PAIR = re.compile(r"(?P<key>[A-Za-z][A-Za-z0-9]*)=(?P<value>.*?)(?=, [A-Za-z][A-Za-z0-9]*=|$)")
_INT_FIELDS = {
    "jobId", "documentId", "ingestionDurationMs", "parsingDurationMs",
    "preprocessingDurationMs", "embeddingDurationMs", "embeddingBatchCount",
    "pgVectorWriteDurationMs", "pgVectorWriteBatchCount",
    "elasticsearchWriteDurationMs", "elasticsearchWriteBatchCount", "chunkCount",
    "requestedCount", "submittedCount", "rejectedCount", "successCount", "failedCount",
    "unresolvedCount", "totalDurationMs", "averageDocumentDurationMs",
    "maxDocumentDurationMs", "slowestDocumentId", "averageQueueWaitMs", "totalAttemptCount",
}
_BOOL_FIELDS = {"success", "settled"}
DOCUMENT_REQUIRED = {
    "jobId", "documentId", "ingestVersion", "success", "ingestionDurationMs",
    "embeddingBatchCount", "pgVectorWriteBatchCount", "elasticsearchWriteBatchCount", "chunkCount",
}
BATCH_REQUIRED = {
    "batchId", "settled", "requestedCount", "submittedCount", "successCount", "failedCount",
    "unresolvedCount", "totalDurationMs", "averageDocumentDurationMs", "maxDocumentDurationMs",
    "averageQueueWaitMs", "totalAttemptCount",
}


class LogParseError(ValueError):
    pass


def _convert(key: str, value: str) -> Any:
    stripped = value.strip()
    if stripped in {"null", "None"}:
        return None
    if key in _INT_FIELDS:
        try:
            return int(stripped)
        except ValueError as exc:
            raise LogParseError(f"{key} is not an integer: {stripped!r}") from exc
    if key in _BOOL_FIELDS:
        if stripped.lower() in {"true", "false"}:
            return stripped.lower() == "true"
        raise LogParseError(f"{key} is not boolean: {stripped!r}")
    return stripped


def parse_metric_line(line: str) -> dict[str, Any] | None:
    marker = DOCUMENT_MARKER if DOCUMENT_MARKER in line else BATCH_MARKER if BATCH_MARKER in line else None
    if marker is None:
        return None
    remainder = line.split(marker, 1)[1].strip()
    pairs = list(_PAIR.finditer(remainder))
    if not pairs:
        raise LogParseError(f"metric line has no key/value fields: {line.rstrip()}")
    record = {match.group("key"): _convert(match.group("key"), match.group("value")) for match in pairs}
    required = DOCUMENT_REQUIRED if marker == DOCUMENT_MARKER else BATCH_REQUIRED
    missing = sorted(required - set(record))
    if missing:
        raise LogParseError(f"metric line missing fields {missing}: {line.rstrip()}")
    record["recordType"] = "document" if marker == DOCUMENT_MARKER else "batch"
    record["rawLine"] = line.rstrip("\r\n")
    return record


def parse_log_files(paths: Iterable[Path]) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    records: list[dict[str, Any]] = []
    errors: list[dict[str, Any]] = []
    for path in paths:
        with path.open("r", encoding="utf-8", errors="replace") as stream:
            for line_number, line in enumerate(stream, 1):
                if DOCUMENT_MARKER not in line and BATCH_MARKER not in line:
                    continue
                try:
                    record = parse_metric_line(line)
                    if record:
                        record["source"] = str(path)
                        record["lineNumber"] = line_number
                        records.append(record)
                except LogParseError as exc:
                    errors.append({"source": str(path), "lineNumber": line_number, "error": str(exc)})
    return records, errors


def _mapping_ids(batch_result: Mapping[str, Any]) -> tuple[str, set[str], set[str]]:
    batch_id = str(batch_result.get("batchId") or "")
    job_ids: set[str] = set()
    document_ids: set[str] = set()
    for item in batch_result.get("results") or batch_result.get("jobs") or []:
        if not isinstance(item, Mapping):
            continue
        job = item.get("job") if isinstance(item.get("job"), Mapping) else item
        job_id = job.get("id") or item.get("jobId")
        document_id = item.get("documentId") or job.get("documentId")
        if job_id is not None:
            job_ids.add(str(job_id))
        if document_id is not None:
            document_ids.add(str(document_id))
    return batch_id, job_ids, document_ids


def _relative_delta(left: float, right: float) -> float:
    return abs(left - right) / max(abs(left), abs(right), 1.0)


def aggregate_ingestion_logs(
    records: Sequence[Mapping[str, Any]],
    batch_result: Mapping[str, Any],
    *,
    runner_duration_ms: int | None = None,
    jobs: Sequence[Mapping[str, Any]] = (),
    tolerance: float = 0.10,
    duration_tolerance_ms: int = 1500,
) -> dict[str, Any]:
    batch_id, job_ids, document_ids = _mapping_ids(batch_result)
    documents = [dict(record) for record in records if record.get("recordType") == "document"
                 and str(record.get("jobId")) in job_ids]
    batches = [dict(record) for record in records if record.get("recordType") == "batch"
               and str(record.get("batchId")) == batch_id]
    unrelated_count = len(records) - len(documents) - len(batches)
    discrepancies: list[dict[str, Any]] = []
    by_job: dict[str, list[dict[str, Any]]] = {}
    for record in documents:
        by_job.setdefault(str(record["jobId"]), []).append(record)
    for job_id, items in by_job.items():
        if len(items) > 1:
            discrepancies.append({"type": "duplicate-document-summary", "jobId": job_id, "count": len(items)})
    missing_jobs = sorted(job_ids - set(by_job))
    if missing_jobs:
        discrepancies.append({"type": "missing-document-summary", "jobIds": missing_jobs})
    if len(batches) > 1:
        discrepancies.append({"type": "duplicate-batch-summary", "batchId": batch_id, "count": len(batches)})
    batch_summary = batches[-1] if batches else None
    if batch_summary is None:
        discrepancies.append({"type": "missing-batch-summary", "batchId": batch_id, "severity": "warning"})
    durable_success = sum(1 for job in jobs if job.get("status") == "SUCCEEDED")
    durable_failed = sum(1 for job in jobs if job.get("status") == "FAILED")
    durable_unresolved = len(job_ids) - durable_success - durable_failed
    durable_attempts = sum(int(job.get("attemptCount") or 0) for job in jobs)
    if batch_summary:
        comparisons = {
            "submittedCount": len(job_ids), "successCount": durable_success,
            "failedCount": durable_failed, "unresolvedCount": durable_unresolved,
            "totalAttemptCount": durable_attempts,
        }
        for field, expected in comparisons.items():
            if int(batch_summary.get(field, -1)) != expected:
                discrepancies.append({"type": "count-mismatch", "field": field,
                                      "backend": batch_summary.get(field), "durable": expected})
        duration_delta = (abs(float(batch_summary["totalDurationMs"]) - float(runner_duration_ms))
                          if runner_duration_ms is not None else 0)
        allowed_delta = (max(duration_tolerance_ms,
                             tolerance * max(float(batch_summary["totalDurationMs"]), float(runner_duration_ms)))
                         if runner_duration_ms is not None else 0)
        if runner_duration_ms is not None and duration_delta > allowed_delta:
            discrepancies.append({"type": "duration-mismatch", "field": "totalDurationMs",
                                  "backend": batch_summary["totalDurationMs"],
                                  "runner": runner_duration_ms, "relativeTolerance": tolerance,
                                  "absoluteToleranceMs": duration_tolerance_ms,
                                  "deltaMs": duration_delta})
    selected_documents = [items[-1] for _, items in sorted(by_job.items())]
    invalid_discrepancies = [item for item in discrepancies if item.get("severity") != "warning"]
    return {
        "schemaVersion": "1.0", "batchId": batch_id, "jobIds": sorted(job_ids),
        "documentIds": sorted(document_ids), "documents": selected_documents,
        "batch": batch_summary, "unrelatedRecordCount": unrelated_count,
        "discrepancies": discrepancies, "crossCheckPassed": not invalid_discrepancies,
        "wallClock": {
            "runnerDurationMs": runner_duration_ms,
            "backendDurationMs": batch_summary.get("totalDurationMs") if batch_summary else None,
            "throughputDenominator": "runner submission-to-last-terminal wall clock",
            "embeddingDurationSemantics": "auxiliary cumulative work time only",
        },
    }


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Aggregate correlated ingestion metric logs")
    parser.add_argument("logs", type=Path, nargs="+")
    parser.add_argument("--batch-result", type=Path, required=True)
    parser.add_argument("--jobs", type=Path)
    parser.add_argument("--runner-duration-ms", type=int)
    parser.add_argument("--tolerance", type=float, default=0.10)
    parser.add_argument("--duration-tolerance-ms", type=int, default=1500)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    batch = json.loads(args.batch_result.read_text(encoding="utf-8"))
    jobs = json.loads(args.jobs.read_text(encoding="utf-8")) if args.jobs else []
    records, errors = parse_log_files(args.logs)
    report = aggregate_ingestion_logs(records, batch, runner_duration_ms=args.runner_duration_ms,
                                      jobs=jobs, tolerance=args.tolerance,
                                      duration_tolerance_ms=args.duration_tolerance_ms)
    report["parseErrors"] = errors
    if errors:
        report["crossCheckPassed"] = False
    write_json_atomic(args.output, report)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
