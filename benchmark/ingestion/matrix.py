from __future__ import annotations

import argparse
import json
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

import yaml

from .models import ExperimentGroup, MatrixConfig


class MatrixError(ValueError):
    """The experiment matrix is unsafe or ambiguous."""


DEFAULT_MATRIX = Path(__file__).with_name("experiment-matrix.yaml")
_GROUP_FIELDS = {
    "id", "priority", "corpus", "model_mode", "role", "worker_count",
    "embedding_concurrency", "embedding_queue_capacity",
    "embedding_max_in_flight_per_document", "embedding_batch_size",
    "vector_write_batch_size", "elasticsearch_bulk_batch_size",
    "pgvector_pool_size", "elasticsearch_enabled", "warmup_rounds",
    "measured_rounds", "embedding_delay_ms", "provider", "model", "tags",
}
_REQUIRED = _GROUP_FIELDS - {"provider", "model", "tags"}
_POSITIVE = {
    "worker_count", "embedding_concurrency", "embedding_queue_capacity",
    "embedding_max_in_flight_per_document", "embedding_batch_size",
    "vector_write_batch_size", "elasticsearch_bulk_batch_size",
    "pgvector_pool_size", "measured_rounds",
}
_NONNEGATIVE = {"warmup_rounds", "embedding_delay_ms"}
_ALIASES = {
    "W": "worker_count", "C": "embedding_concurrency",
    "Q": "embedding_queue_capacity", "F": "embedding_max_in_flight_per_document",
    "EB": "embedding_batch_size", "VB": "vector_write_batch_size",
    "ESB": "elasticsearch_bulk_batch_size", "P": "pgvector_pool_size",
}
_RANGES = {
    "worker_count": (1, 64), "embedding_concurrency": (1, 64),
    "embedding_queue_capacity": (1, 10_000),
    "embedding_max_in_flight_per_document": (1, 64),
    "embedding_batch_size": (1, 1_000), "vector_write_batch_size": (1, 5_000),
    "elasticsearch_bulk_batch_size": (1, 5_000), "pgvector_pool_size": (1, 128),
    "measured_rounds": (1, 100), "warmup_rounds": (0, 10),
    "embedding_delay_ms": (0, 600_000),
}


class _UniqueKeyLoader(yaml.SafeLoader):
    pass


def _construct_unique_mapping(loader: yaml.SafeLoader, node: yaml.MappingNode, deep: bool = False):
    mapping: dict[Any, Any] = {}
    for key_node, value_node in node.value:
        key = loader.construct_object(key_node, deep=deep)
        if key in mapping:
            raise MatrixError(f"duplicate YAML key: {key}")
        mapping[key] = loader.construct_object(value_node, deep=deep)
    return mapping


_UniqueKeyLoader.add_constructor(yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, _construct_unique_mapping)


def _normalize_fields(raw: Mapping[str, Any], context: str) -> dict[str, Any]:
    normalized: dict[str, Any] = {}
    for key, value in raw.items():
        key_string = str(key)
        if "document-concurrency" in key_string or key_string == "document_concurrency":
            raise MatrixError(
                f"{context}.{key_string}: obsolete document-concurrency is forbidden; "
                "worker_count/rag.ingestion.worker-count is authoritative"
            )
        canonical = _ALIASES.get(key_string, key_string)
        if canonical in normalized:
            raise MatrixError(f"{context}: duplicate field via alias: {canonical}")
        normalized[canonical] = value
    unknown = sorted(set(normalized) - _GROUP_FIELDS)
    if unknown:
        raise MatrixError(f"{context}: unknown fields: {', '.join(unknown)}")
    return normalized


def _integer(group_id: str, field: str, value: Any, minimum: int, maximum: int) -> int:
    if isinstance(value, bool) or not isinstance(value, int):
        raise MatrixError(f"group {group_id}.{field} must be an integer")
    if value < minimum:
        raise MatrixError(f"group {group_id}.{field} must be >= {minimum}, got {value}")
    if value > maximum:
        raise MatrixError(f"group {group_id}.{field} must be <= {maximum}, got {value}")
    return value


def _build_group(raw: Mapping[str, Any], defaults: Mapping[str, Any], index: int) -> ExperimentGroup:
    group_raw = _normalize_fields(raw, f"groups[{index}]")
    merged = dict(defaults)
    merged.update(group_raw)
    missing = sorted(field for field in _REQUIRED if field not in merged)
    group_id = str(merged.get("id") or f"groups[{index}]")
    if missing:
        raise MatrixError(f"group {group_id}: missing fields: {', '.join(missing)}")
    for field in _POSITIVE | _NONNEGATIVE:
        minimum, maximum = _RANGES[field]
        merged[field] = _integer(group_id, field, merged[field], minimum, maximum)
    if not isinstance(merged["elasticsearch_enabled"], bool):
        raise MatrixError(f"group {group_id}.elasticsearch_enabled must be boolean")
    if not isinstance(merged["id"], str) or not merged["id"].strip():
        raise MatrixError(f"groups[{index}].id must be a non-empty string")
    if merged["model_mode"] not in {"mock", "real"}:
        raise MatrixError(f"group {group_id}.model_mode must be mock or real")
    if merged["priority"] not in {"P0", "P1", "P2"}:
        raise MatrixError(f"group {group_id}.priority must be P0, P1, or P2")
    role = str(merged["role"])
    provider = merged.get("provider")
    model = merged.get("model")
    if role == "real_confirmation" and merged["model_mode"] != "real":
        raise MatrixError(f"group {group_id}: real_confirmation requires model_mode=real")
    if merged["model_mode"] == "real" and (not provider or not model):
        raise MatrixError(f"group {group_id}: real mode requires provider and model metadata")
    if merged["model_mode"] == "mock" and (provider or model):
        raise MatrixError(f"group {group_id}: mock mode must not declare real provider/model metadata")
    if not merged["elasticsearch_enabled"] and "elasticsearch" in role.lower() and group_id != "E0":
        raise MatrixError(f"group {group_id}: Elasticsearch role requires elasticsearch_enabled=true")
    tags = merged.get("tags") or []
    if not isinstance(tags, list) or not all(isinstance(item, str) for item in tags):
        raise MatrixError(f"group {group_id}.tags must be a string list")
    return ExperimentGroup(
        id=merged["id"], priority=merged["priority"], corpus=merged["corpus"],
        model_mode=merged["model_mode"], role=role,
        worker_count=merged["worker_count"],
        embedding_concurrency=merged["embedding_concurrency"],
        embedding_queue_capacity=merged["embedding_queue_capacity"],
        embedding_max_in_flight_per_document=merged["embedding_max_in_flight_per_document"],
        embedding_batch_size=merged["embedding_batch_size"],
        vector_write_batch_size=merged["vector_write_batch_size"],
        elasticsearch_bulk_batch_size=merged["elasticsearch_bulk_batch_size"],
        pgvector_pool_size=merged["pgvector_pool_size"],
        elasticsearch_enabled=merged["elasticsearch_enabled"],
        warmup_rounds=merged["warmup_rounds"], measured_rounds=merged["measured_rounds"],
        embedding_delay_ms=merged["embedding_delay_ms"], provider=provider, model=model,
        tags=tuple(tags),
    )


def load_matrix(path: Path = DEFAULT_MATRIX) -> MatrixConfig:
    try:
        payload = yaml.load(path.read_text(encoding="utf-8"), Loader=_UniqueKeyLoader)
    except (OSError, yaml.YAMLError) as exc:
        raise MatrixError(f"cannot load matrix {path}: {exc}") from exc
    if not isinstance(payload, dict):
        raise MatrixError("matrix root must be an object")
    unknown_root = sorted(set(payload) - {"schema_version", "defaults", "groups"})
    if unknown_root:
        raise MatrixError(f"matrix root has unknown fields: {', '.join(unknown_root)}")
    defaults_raw = payload.get("defaults") or {}
    groups_raw = payload.get("groups")
    if not isinstance(defaults_raw, dict) or not isinstance(groups_raw, list):
        raise MatrixError("matrix defaults must be an object and groups must be a list")
    defaults = _normalize_fields(defaults_raw, "defaults")
    if "id" in defaults:
        raise MatrixError("defaults.id is ambiguous and forbidden")
    groups = tuple(_build_group(item, defaults, index) if isinstance(item, dict) else
                   (_ for _ in ()).throw(MatrixError(f"groups[{index}] must be an object"))
                   for index, item in enumerate(groups_raw))
    identifiers = [group.id for group in groups]
    duplicates = sorted({value for value in identifiers if identifiers.count(value) > 1})
    if duplicates:
        raise MatrixError(f"duplicate group ids: {', '.join(duplicates)}")
    return MatrixConfig(
        schema_version=str(payload.get("schema_version") or "1.0"),
        defaults=defaults, groups=groups, source_path=path.resolve(),
    )


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate and inspect ingestion experiment matrix")
    parser.add_argument("--matrix", type=Path, default=DEFAULT_MATRIX)
    parser.add_argument("--group")
    parser.add_argument("--environment", action="store_true")
    args = parser.parse_args(argv)
    matrix = load_matrix(args.matrix)
    if args.group:
        group = matrix.group(args.group)
        payload = group.environment if args.environment else group.to_dict()
    else:
        payload = {"schemaVersion": matrix.schema_version,
                   "groups": [group.to_dict() for group in matrix.groups]}
    print(json.dumps(payload, ensure_ascii=False, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
