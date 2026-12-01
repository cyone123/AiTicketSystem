from __future__ import annotations

import argparse
import json
from collections import Counter, defaultdict
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

from benchmark.common.artifacts import write_json_atomic

from .models import CorrectnessResult, InvariantResult
from .storage import (
    ElasticsearchConfig,
    ElasticsearchReadClient,
    MySqlConfig,
    MySqlReadClient,
)


def _invariant(name: str, passed: bool, message: str, affected: Sequence[Any] = (), **details: Any) -> InvariantResult:
    return InvariantResult(name, passed, message, tuple(str(value) for value in affected), details)


def _indexed(rows: Sequence[Mapping[str, Any]]) -> dict[str, list[Mapping[str, Any]]]:
    result: dict[str, list[Mapping[str, Any]]] = defaultdict(list)
    for row in rows:
        result[str(row.get("sourceDocumentId"))].append(row)
    return result


def validate_round(
    batch_result: Mapping[str, Any],
    jobs: Sequence[Mapping[str, Any]],
    source_documents: Sequence[Mapping[str, Any]],
    elasticsearch_rows: Sequence[Mapping[str, Any]],
    expected_chunks: Mapping[str, int],
    *,
    log_summary: Mapping[str, Any] | None = None,
    allow_retries: bool = False,
) -> CorrectnessResult:
    invariants: list[InvariantResult] = []
    submitted = int(batch_result.get("submittedCount") or 0)
    requested = int(batch_result.get("requestedCount") or submitted)
    successes = [job for job in jobs if job.get("status") == "SUCCEEDED"]
    failures = [job for job in jobs if job.get("status") == "FAILED"]
    unresolved = [job for job in jobs if job.get("status") not in {"SUCCEEDED", "FAILED"}]
    attempts = sum(int(job.get("attemptCount") or 0) for job in jobs)
    invariants.append(_invariant("submission-count", submitted == requested == len(jobs),
                                 f"requested={requested}, submitted={submitted}, jobs={len(jobs)}"))
    invariants.append(_invariant("terminal-success", len(successes) == submitted and not failures and not unresolved,
                                 f"success={len(successes)}, failed={len(failures)}, unresolved={len(unresolved)}",
                                 [job.get("id") for job in failures + unresolved]))
    attempt_ok = attempts >= submitted if allow_retries else attempts == submitted
    invariants.append(_invariant("attempt-count", attempt_ok,
                                 f"attempts={attempts}, expected={'at least' if allow_retries else 'exactly'} {submitted}"))

    job_by_document = {str(job.get("documentId")): job for job in jobs}
    source_by_id = {str(document.get("id")): document for document in source_documents}
    missing_sources = sorted(set(job_by_document) - set(source_by_id))
    invariants.append(_invariant("source-document-presence", not missing_sources,
                                 "all submitted source documents are readable" if not missing_sources else "missing source documents",
                                 missing_sources))
    bad_ready: list[str] = []
    for document_id, job in job_by_document.items():
        source = source_by_id.get(document_id, {})
        if source.get("readyIngestVersion") != job.get("ingestVersion"):
            bad_ready.append(document_id)
    invariants.append(_invariant("ready-version-publication", not bad_ready,
                                 "ready versions match successful job versions" if not bad_ready else "ready-version mismatch",
                                 bad_ready))

    chunks = _indexed(elasticsearch_rows)
    index_failures: list[str] = []
    index_details: dict[str, Any] = {}
    for document_id, job in job_by_document.items():
        rows = chunks.get(document_id, [])
        expected = expected_chunks.get(document_id)
        versions = {row.get("ingestVersion") for row in rows}
        chunk_indexes = [str(row.get("chunkIndex")) for row in rows]
        duplicates = sorted(key for key, count in Counter(chunk_indexes).items() if count > 1)
        missing_embeddings = sum(not row.get("hasEmbedding") for row in rows)
        passed = (expected is not None and len(rows) == expected
                  and versions == {job.get("ingestVersion")} and not duplicates and not missing_embeddings)
        index_details[document_id] = {
            "expected": expected, "actual": len(rows),
            "versions": sorted(str(item) for item in versions),
            "duplicateChunkIndexes": duplicates, "missingEmbeddings": missing_embeddings,
        }
        if not passed:
            index_failures.append(document_id)
    invariants.append(_invariant("elasticsearch-current-version", not index_failures,
                                 "Elasticsearch chunk count, version, identity and embeddings match" if not index_failures
                                 else "Elasticsearch chunk count/version/identity/embedding mismatch", index_failures,
                                 documents=index_details))

    warnings: list[str] = []
    if log_summary is not None:
        crosscheck = bool(log_summary.get("crossCheckPassed"))
        invariants.append(_invariant("metric-cross-check", crosscheck,
                                     "independent metric sources agree" if crosscheck else "metric discrepancies exceed tolerance",
                                     details=log_summary.get("discrepancies") or []))
        if any(item.get("type") == "missing-batch-summary" for item in log_summary.get("discrepancies") or []):
            warnings.append("backend batch summary missing; durable jobs remain preserved but cross-check is incomplete")
    passed = all(item.passed for item in invariants)
    return CorrectnessResult(passed, passed, tuple(invariants), tuple(warnings))


def validate_with_storage(batch_result: Mapping[str, Any], expected_chunks: Mapping[str, int], *,
                          log_summary: Mapping[str, Any] | None = None,
                          allow_retries: bool = False) -> CorrectnessResult:
    results = batch_result.get("results") or []
    job_ids = [str((item.get("job") or {}).get("id")) for item in results if (item.get("job") or {}).get("id")]
    document_ids = [str(item.get("documentId")) for item in results if item.get("documentId")]
    mysql = MySqlReadClient(MySqlConfig.from_env())
    jobs = mysql.jobs(job_ids)
    sources = mysql.source_documents(document_ids)
    rows = ElasticsearchReadClient(ElasticsearchConfig.from_env()).rows(document_ids)
    return validate_round(batch_result, jobs, sources, rows, expected_chunks,
                          log_summary=log_summary, allow_retries=allow_retries)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate ingestion correctness against isolated stores")
    parser.add_argument("--batch-result", type=Path, required=True)
    parser.add_argument("--expected-chunks", type=Path, required=True,
                        help="JSON object mapping source document id to frozen chunk count")
    parser.add_argument("--log-summary", type=Path)
    parser.add_argument("--allow-retries", action="store_true")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    batch = json.loads(args.batch_result.read_text(encoding="utf-8"))
    expected = json.loads(args.expected_chunks.read_text(encoding="utf-8"))
    log_summary = json.loads(args.log_summary.read_text(encoding="utf-8")) if args.log_summary else None
    result = validate_with_storage(batch, {str(key): int(value) for key, value in expected.items()},
                                   log_summary=log_summary, allow_retries=args.allow_retries)
    write_json_atomic(args.output, result.to_dict())
    return 0 if result.passed else 2


if __name__ == "__main__":
    raise SystemExit(main())
