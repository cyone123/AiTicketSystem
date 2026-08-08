from __future__ import annotations

import argparse
import json
import os
import re
import shutil
from collections.abc import Mapping, Sequence
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

import requests

from benchmark.tools.experiment_manifest import sanitize

from .storage import (
    ElasticsearchConfig,
    MySqlConfig,
    PgVectorConfig,
    StorageError,
)

ACKNOWLEDGMENT = "DELETE_BENCHMARK_RUN"
DROP_ACKNOWLEDGMENT = "DROP_DEDICATED_BENCHMARK_RESOURCES"
KNOWN_UNSAFE = {"handbook", "smartticket-rag-chunks", "ai_project", "mysql", "postgres"}
_UNRESOLVED = re.compile(r"\$\{|%[A-Za-z_][A-Za-z0-9_]*%|\$[A-Za-z_][A-Za-z0-9_]*")


class CleanupRefused(ValueError):
    pass


@dataclass(frozen=True)
class CleanupTargets:
    profile: str
    marker: str
    mysql_database: str
    pgvector_table: str
    elasticsearch_url: str
    elasticsearch_index: str
    backend_url: str
    result_path: Path
    results_root: Path

    def redacted(self) -> Mapping[str, Any]:
        return sanitize({**asdict(self), "result_path": str(self.result_path), "results_root": str(self.results_root)})


def _require_marker(value: str, marker: str, label: str) -> None:
    if _UNRESOLVED.search(value):
        raise CleanupRefused(f"{label} contains an unresolved variable")
    if value.lower() in KNOWN_UNSAFE or marker.lower() not in value.lower():
        raise CleanupRefused(f"{label} {value!r} is not an explicitly marked benchmark resource")


def _local_endpoint(value: str, label: str) -> None:
    parsed = urlsplit(value)
    if parsed.scheme not in {"http", "https"} or parsed.hostname not in {"localhost", "127.0.0.1", "::1"}:
        raise CleanupRefused(f"{label} must resolve to an explicit local benchmark endpoint")


def resolve_targets(repo: Path, result_path: Path, *, acknowledgment: str,
                    marker: str = "benchmark", profile: str | None = None,
                    backend_url: str | None = None) -> CleanupTargets:
    if acknowledgment != ACKNOWLEDGMENT:
        raise CleanupRefused(f"explicit acknowledgment must equal {ACKNOWLEDGMENT}")
    active_profile = profile or os.getenv("SPRING_PROFILES_ACTIVE", "")
    if active_profile != "benchmark":
        raise CleanupRefused("SPRING_PROFILES_ACTIVE must equal benchmark")
    if not marker or _UNRESOLVED.search(marker):
        raise CleanupRefused("benchmark marker must be a resolved non-empty value")
    mysql = MySqlConfig.from_env()
    pg = PgVectorConfig.from_env()
    es = ElasticsearchConfig.from_env()
    backend = (backend_url or os.getenv("BENCHMARK_BASE_URL", "http://localhost:8080")).rstrip("/")
    _require_marker(mysql.database, marker, "MySQL database")
    _require_marker(pg.table, marker, "PgVector table")
    _require_marker(es.index, marker, "Elasticsearch index")
    _local_endpoint(es.base_url, "Elasticsearch URL")
    _local_endpoint(backend, "backend URL")
    results_root = (repo / "benchmark" / "results").resolve()
    resolved_result = result_path.resolve()
    if resolved_result in {repo.resolve(), results_root} or results_root not in resolved_result.parents:
        raise CleanupRefused("result path must be a strict child of benchmark/results")
    if _UNRESOLVED.search(str(resolved_result)):
        raise CleanupRefused("result path contains an unresolved variable")
    return CleanupTargets(active_profile, marker, mysql.database, pg.table, es.base_url, es.index,
                          backend, resolved_result, results_root)


def _load_scope(result_path: Path) -> dict[str, Any]:
    batch_path = result_path / "batch-result.json"
    jobs_path = result_path / "jobs.json"
    if not batch_path.exists() or not jobs_path.exists():
        raise CleanupRefused("run cleanup requires batch-result.json and jobs.json")
    batch = json.loads(batch_path.read_text(encoding="utf-8"))
    jobs = json.loads(jobs_path.read_text(encoding="utf-8"))
    documents = sorted({str(item.get("documentId")) for item in batch.get("documents") or [] if item.get("documentId")})
    job_ids = sorted({str(job.get("id")) for job in jobs if job.get("id")})
    versions = sorted({str(job.get("ingestVersion")) for job in jobs if job.get("ingestVersion")})
    if not documents or not job_ids or not versions:
        raise CleanupRefused("run scope did not resolve exact document, job, and ingest-version identifiers")
    manifest_path = result_path / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8")) if manifest_path.exists() else {}
    es_enabled = bool(((manifest.get("parameters") or {}).get("group") or {}).get("elasticsearch_enabled"))
    return {"documentIds": documents, "jobIds": job_ids, "ingestVersions": versions,
            "elasticsearchEnabled": es_enabled}


def cleanup_plan(targets: CleanupTargets, scope: Mapping[str, Any], *,
                 delete_results: bool, drop_dedicated: bool) -> dict[str, Any]:
    serialized_scope = {key: (list(value) if isinstance(value, (list, tuple)) else value) for key, value in scope.items()}
    es_actions = ["delete Elasticsearch run documents"] if scope.get("elasticsearchEnabled") or drop_dedicated else ["skip Elasticsearch: disabled for this run"]
    return {"targets": targets.redacted(), "scope": serialized_scope,
            "actions": es_actions + ["delete PgVector run versions",
                        "delete MySQL run jobs and source documents"]
                       + (["delete exact result directory"] if delete_results else [])
                       + (["drop dedicated PgVector table and Elasticsearch index"] if drop_dedicated else []),
            "idempotent": True}


def execute_cleanup(targets: CleanupTargets, scope: Mapping[str, Any], *,
                    delete_results: bool = False, drop_dedicated: bool = False,
                    drop_acknowledgment: str | None = None) -> None:
    if drop_dedicated and drop_acknowledgment != DROP_ACKNOWLEDGMENT:
        raise CleanupRefused(f"dropping dedicated resources requires {DROP_ACKNOWLEDGMENT}")
    documents = list(scope["documentIds"])
    versions = list(scope["ingestVersions"])
    jobs = list(scope["jobIds"])
    es = ElasticsearchConfig.from_env()
    auth = (es.username, es.password or "") if es.username else None
    if scope.get("elasticsearchEnabled") or drop_dedicated:
        response = requests.post(
            f"{es.base_url}/{es.index}/_delete_by_query", auth=auth, timeout=(5, 30),
            json={"query": {"bool": {"should": [
                {"terms": {"source_doc_id": documents}}, {"terms": {"ingest_version": versions}}
            ], "minimum_should_match": 1}}},
        )
        if response.status_code not in {200, 404}:
            raise StorageError(f"Elasticsearch cleanup failed: {sanitize(response.text)}")

    pg = PgVectorConfig.from_env()
    try:
        import psycopg  # type: ignore
        from psycopg import sql  # type: ignore
    except ImportError as exc:
        raise StorageError("psycopg is required for cleanup") from exc
    with (
        psycopg.connect(host=pg.host, port=pg.port, dbname=pg.database, user=pg.user,
                        password=pg.password, connect_timeout=5) as connection,
        connection.cursor() as cursor,
    ):
        cursor.execute(sql.SQL("DELETE FROM {} WHERE metadata->>'source_doc_id' = ANY(%s) "
                               "OR metadata->>'ingest_version' = ANY(%s)").format(sql.Identifier(pg.table)),
                       (documents, versions))
        if drop_dedicated:
            cursor.execute(sql.SQL("DROP TABLE IF EXISTS {}").format(sql.Identifier(pg.table)))

    mysql = MySqlConfig.from_env()
    try:
        import pymysql  # type: ignore
    except ImportError as exc:
        raise StorageError("PyMySQL is required for cleanup") from exc
    placeholders_jobs = ",".join(["%s"] * len(jobs))
    placeholders_documents = ",".join(["%s"] * len(documents))
    with pymysql.connect(host=mysql.host, port=mysql.port, user=mysql.user, password=mysql.password,
                         database=mysql.database, connect_timeout=5) as connection:
        with connection.cursor() as cursor:
            cursor.execute(f"DELETE FROM document_ingest_job WHERE id IN ({placeholders_jobs})", jobs)
            cursor.execute(f"DELETE FROM source_document WHERE id IN ({placeholders_documents})", documents)
        connection.commit()
    if drop_dedicated:
        response = requests.delete(f"{es.base_url}/{es.index}", auth=auth, timeout=(5, 30))
        if response.status_code not in {200, 404}:
            raise StorageError(f"Elasticsearch index removal failed: {sanitize(response.text)}")
    if delete_results and targets.result_path.exists():
        # The resolved strict-child invariant is rechecked immediately before recursive deletion.
        resolved = targets.result_path.resolve()
        if targets.results_root not in resolved.parents:
            raise CleanupRefused("result path escaped benchmark/results before deletion")
        shutil.rmtree(resolved)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Fail-closed cleanup for one isolated ingestion benchmark run")
    parser.add_argument("--repo", type=Path, default=Path.cwd())
    parser.add_argument("--result-path", type=Path, required=True)
    parser.add_argument("--acknowledgment", required=True)
    parser.add_argument("--marker", default="benchmark")
    parser.add_argument("--profile")
    parser.add_argument("--backend-url")
    parser.add_argument("--execute", action="store_true", help="default is a mutation-free dry run")
    parser.add_argument("--delete-results", action="store_true")
    parser.add_argument("--drop-dedicated", action="store_true")
    parser.add_argument("--drop-acknowledgment")
    args = parser.parse_args(argv)
    targets = resolve_targets(args.repo.resolve(), args.result_path, acknowledgment=args.acknowledgment,
                              marker=args.marker, profile=args.profile, backend_url=args.backend_url)
    scope = _load_scope(targets.result_path)
    plan = cleanup_plan(targets, scope, delete_results=args.delete_results, drop_dedicated=args.drop_dedicated)
    print(json.dumps(plan, ensure_ascii=False, indent=2, default=str))
    if args.execute:
        execute_cleanup(targets, scope, delete_results=args.delete_results,
                        drop_dedicated=args.drop_dedicated, drop_acknowledgment=args.drop_acknowledgment)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
