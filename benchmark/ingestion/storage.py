from __future__ import annotations

import os
import re
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from typing import Any

import requests

from benchmark.tools.experiment_manifest import sanitize

class StorageError(RuntimeError):
    pass


@dataclass(frozen=True)
class MySqlConfig:
    host: str
    port: int
    database: str
    user: str
    password: str

    @classmethod
    def from_env(cls) -> MySqlConfig:
        # BENCHMARK_MYSQL_URL follows jdbc:mysql://host:port/database[?query].
        raw = os.getenv("BENCHMARK_MYSQL_URL", "jdbc:mysql://localhost:3306/ai_ticket_benchmark")
        match = re.fullmatch(r"jdbc:mysql://([^/:?]+)(?::(\d+))?/([^?]+)(?:\?.*)?", raw)
        if not match:
            raise StorageError("BENCHMARK_MYSQL_URL must be an exact jdbc:mysql URL")
        return cls(match.group(1), int(match.group(2) or 3306), match.group(3),
                   os.getenv("BENCHMARK_MYSQL_USERNAME", "root"),
                   os.getenv("BENCHMARK_MYSQL_PASSWORD", ""))


@dataclass(frozen=True)
class ElasticsearchConfig:
    base_url: str
    index: str
    username: str | None = None
    password: str | None = None

    @classmethod
    def from_env(cls) -> ElasticsearchConfig:
        return cls(os.getenv("BENCHMARK_ELASTICSEARCH_URL", "http://localhost:9200").rstrip("/"),
                   os.getenv("BENCHMARK_ELASTICSEARCH_INDEX", "smartticket-rag-chunks-v2-benchmark"),
                   os.getenv("BENCHMARK_ELASTICSEARCH_USERNAME") or None,
                   os.getenv("BENCHMARK_ELASTICSEARCH_PASSWORD") or None)


def _placeholders(count: int) -> str:
    if count <= 0:
        raise StorageError("identifier list cannot be empty")
    return ",".join(["%s"] * count)


class MySqlReadClient:
    def __init__(self, config: MySqlConfig) -> None:
        self.config = config

    def _connect(self):
        try:
            import pymysql  # type: ignore
        except ImportError as exc:
            raise StorageError("PyMySQL is required; install benchmark/ingestion/requirements.txt") from exc
        return pymysql.connect(host=self.config.host, port=self.config.port, user=self.config.user,
                               password=self.config.password, database=self.config.database,
                               cursorclass=pymysql.cursors.DictCursor, connect_timeout=5, read_timeout=15)

    def source_documents(self, document_ids: Iterable[str | int]) -> list[dict[str, Any]]:
        ids = list(document_ids)
        with self._connect() as connection, connection.cursor() as cursor:
            cursor.execute(
                "SELECT id, title, status, current_ingest_job_id AS currentIngestJobId, "
                "ready_ingest_version AS readyIngestVersion FROM source_document WHERE id IN ("
                + _placeholders(len(ids)) + ")", ids)
            return list(cursor.fetchall())

    def jobs(self, job_ids: Iterable[str | int]) -> list[dict[str, Any]]:
        ids = list(job_ids)
        with self._connect() as connection, connection.cursor() as cursor:
            cursor.execute(
                "SELECT id, document_id AS documentId, status, phase, attempt_count AS attemptCount, "
                "ingest_version AS ingestVersion, create_time AS createTime, started_at AS startedAt, "
                "finished_at AS finishedAt FROM document_ingest_job WHERE id IN ("
                + _placeholders(len(ids)) + ")", ids)
            rows = list(cursor.fetchall())
        for row in rows:
            for key, value in list(row.items()):
                if hasattr(value, "isoformat"):
                    row[key] = value.isoformat()
        return rows


class ElasticsearchReadClient:
    def __init__(self, config: ElasticsearchConfig, session: requests.Session | None = None) -> None:
        self.config = config
        self.session = session or requests.Session()

    @property
    def auth(self) -> tuple[str, str] | None:
        return ((self.config.username, self.config.password or "") if self.config.username else None)

    def rows(self, document_ids: Iterable[str | int]) -> list[dict[str, Any]]:
        ids = [str(item) for item in document_ids]
        response = self.session.post(
            f"{self.config.base_url}/{self.config.index}/_search", auth=self.auth, timeout=(5, 30),
            params={"allow_partial_search_results": "false"},
            json={"size": 10000, "_source": ["source_doc_id", "ingest_version", "chunk_index"],
                  "query": {"bool": {"filter": {"terms": {"source_doc_id": ids}},
                                     "should": {"exists": {"field": "embedding", "_name": "has_embedding"}}}}},
        )
        if not response.ok:
            raise StorageError(f"Elasticsearch validation failed: {sanitize(response.text)}")
        payload = response.json()
        return [{"sourceDocumentId": hit.get("_source", {}).get("source_doc_id"),
                 "ingestVersion": hit.get("_source", {}).get("ingest_version"),
                 "chunkIndex": hit.get("_source", {}).get("chunk_index"),
                 "hasEmbedding": "has_embedding" in hit.get("matched_queries", [])}
                for hit in payload.get("hits", {}).get("hits", [])]


def redacted_storage_config(config: Any) -> Mapping[str, Any]:
    return sanitize(vars(config))
