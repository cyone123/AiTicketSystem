from __future__ import annotations

from collections.abc import Mapping
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any

TERMINAL_JOB_STATUSES = frozenset({"SUCCEEDED", "FAILED"})


@dataclass(frozen=True)
class CorpusFile:
    name: str
    byte_size: int
    sha256: str
    expected_chunk_count: int | None = None


@dataclass(frozen=True)
class CorpusManifest:
    schema_version: str
    generator_version: str
    name: str
    purpose: str
    seed: int
    files: tuple[CorpusFile, ...]
    expected_total_chunks: int | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "schemaVersion": self.schema_version,
            "generatorVersion": self.generator_version,
            "name": self.name,
            "purpose": self.purpose,
            "seed": self.seed,
            "expectedTotalChunks": self.expected_total_chunks,
            "files": [
                {
                    "name": item.name,
                    "byteSize": item.byte_size,
                    "sha256": item.sha256,
                    "expectedChunkCount": item.expected_chunk_count,
                }
                for item in self.files
            ],
        }


@dataclass(frozen=True)
class ExperimentGroup:
    id: str
    priority: str
    corpus: str
    model_mode: str
    role: str
    worker_count: int
    embedding_concurrency: int
    embedding_queue_capacity: int
    embedding_max_in_flight_per_document: int
    embedding_batch_size: int
    vector_write_batch_size: int
    elasticsearch_bulk_batch_size: int
    pgvector_pool_size: int
    elasticsearch_enabled: bool
    warmup_rounds: int
    measured_rounds: int
    embedding_delay_ms: int
    provider: str | None = None
    model: str | None = None
    tags: tuple[str, ...] = ()

    @property
    def environment(self) -> dict[str, str]:
        values = {
            "SPRING_PROFILES_ACTIVE": "benchmark",
            "RAG_INGESTION_WORKER_COUNT": self.worker_count,
            "RAG_INGESTION_EMBEDDING_CONCURRENCY": self.embedding_concurrency,
            "RAG_INGESTION_EMBEDDING_QUEUE_CAPACITY": self.embedding_queue_capacity,
            "RAG_INGESTION_EMBEDDING_MAX_IN_FLIGHT_PER_DOCUMENT": self.embedding_max_in_flight_per_document,
            "RAG_INGESTION_EMBEDDING_BATCH_SIZE": self.embedding_batch_size,
            "RAG_INGESTION_VECTOR_WRITE_BATCH_SIZE": self.vector_write_batch_size,
            "RAG_INGESTION_ELASTICSEARCH_BULK_BATCH_SIZE": self.elasticsearch_bulk_batch_size,
            "EMBEDDING_STORE_MAXIMUM_POOL_SIZE": self.pgvector_pool_size,
            "BENCHMARK_ELASTICSEARCH_ENABLED": str(self.elasticsearch_enabled).lower(),
            "BENCHMARK_EMBEDDING_DELAY_MS": self.embedding_delay_ms,
            "BENCHMARK_INGESTION_MODEL_MODE": self.model_mode,
        }
        if self.provider:
            values["BENCHMARK_REAL_EMBEDDING_PROVIDER"] = self.provider
        if self.model:
            values["BENCHMARK_REAL_EMBEDDING_MODEL"] = self.model
        return {key: str(value) for key, value in values.items()}

    def to_dict(self) -> dict[str, Any]:
        result = asdict(self)
        result["tags"] = list(self.tags)
        result["environment"] = self.environment
        return result


@dataclass(frozen=True)
class MatrixConfig:
    schema_version: str
    defaults: Mapping[str, Any]
    groups: tuple[ExperimentGroup, ...]
    source_path: Path

    def group(self, group_id: str) -> ExperimentGroup:
        matches = [group for group in self.groups if group.id == group_id]
        if len(matches) != 1:
            raise KeyError(f"experiment group {group_id!r} resolved to {len(matches)} entries")
        return matches[0]


@dataclass(frozen=True)
class BatchJobMapping:
    batch_id: str
    requested_count: int
    submitted_count: int
    failed_count: int
    submitted_at_utc: str
    jobs: tuple[Mapping[str, Any], ...]


@dataclass(frozen=True)
class RoundDescriptor:
    experiment_id: str
    group_id: str
    round_number: int
    measured: bool
    output_dir: Path


@dataclass(frozen=True)
class InvariantResult:
    name: str
    passed: bool
    message: str
    affected_ids: tuple[str, ...] = ()
    details: Mapping[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return {
            "name": self.name,
            "passed": self.passed,
            "message": self.message,
            "affectedIds": list(self.affected_ids),
            "details": dict(self.details),
        }


@dataclass(frozen=True)
class CorrectnessResult:
    passed: bool
    performance_included: bool
    invariants: tuple[InvariantResult, ...]
    warnings: tuple[str, ...] = ()

    def to_dict(self) -> dict[str, Any]:
        return {
            "schemaVersion": "1.0",
            "passed": self.passed,
            "performanceIncluded": self.performance_included,
            "warnings": list(self.warnings),
            "invariants": [item.to_dict() for item in self.invariants],
        }


@dataclass(frozen=True)
class ReportEligibility:
    eligible: bool
    reasons: tuple[str, ...]
    evidence_label: str
    candidate: str | None = None
