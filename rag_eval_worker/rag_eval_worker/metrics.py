from __future__ import annotations

from dataclasses import dataclass
import json
import math
from typing import Any, Iterable


@dataclass(frozen=True)
class MetricResult:
    metrics: dict[str, float | int | bool]
    pass_flag: bool


def parse_json_list(value: str | list[Any] | None) -> list[Any]:
    if value is None:
        return []
    if isinstance(value, list):
        return value
    if not value:
        return []
    parsed = json.loads(value)
    return parsed if isinstance(parsed, list) else []


def normalize_chunk_ids(value: str | list[Any] | None) -> list[str]:
    raw = parse_json_list(value)
    result: list[str] = []
    for item in raw:
        if isinstance(item, dict):
            chunk_id = item.get("chunkId")
        else:
            chunk_id = item
        if chunk_id is not None:
            result.append(str(chunk_id))
    return result


def normalize_entity_ids(value: str | list[Any] | None) -> list[str]:
    return [str(item) for item in parse_json_list(value) if item is not None]


def compute_knowledge_base_routing_metrics(
    expected_knowledge_base_ids: Iterable[str],
    selected_knowledge_base_ids: Iterable[str],
) -> dict[str, float]:
    expected = set(str(item) for item in expected_knowledge_base_ids)
    selected = set(str(item) for item in selected_knowledge_base_ids)
    matched = expected.intersection(selected)
    extras = selected.difference(expected)
    missing = expected.difference(selected)
    precision = len(matched) / len(selected) if selected else (1.0 if not expected else 0.0)
    recall = len(matched) / len(expected) if expected else 1.0
    return {
        "knowledge_base_route_exact_match": 1.0 if expected == selected else 0.0,
        "knowledge_base_precision": precision,
        "knowledge_base_recall": recall,
        "knowledge_base_over_selection_rate": len(extras) / len(selected) if selected else 0.0,
        "knowledge_base_under_selection_rate": len(missing) / len(expected) if expected else 0.0,
    }


def compute_retrieval_metrics(
    expected_chunk_ids: Iterable[str],
    retrieved_chunk_ids: Iterable[str],
    final_chunk_ids: Iterable[str],
    k: int = 5,
) -> dict[str, float]:
    expected = [str(item) for item in expected_chunk_ids if item]
    retrieved = [str(item) for item in retrieved_chunk_ids if item]
    final = [str(item) for item in final_chunk_ids if item]
    if not expected:
        # 没有 expectedChunkIds 基准时不产出检索指标，由调用方标记基准缺失
        return {}

    top_k = retrieved[:k]
    expected_set = set(expected)
    hit_at_k = 1.0 if expected_set.intersection(top_k) else 0.0
    recall_at_k = len(expected_set.intersection(top_k)) / len(expected_set)
    mrr = reciprocal_rank(expected_set, retrieved)
    ndcg = ndcg_at_k(expected_set, retrieved, k)
    context_precision = len(expected_set.intersection(final)) / len(final) if final else 0.0
    context_recall = len(expected_set.intersection(final)) / len(expected_set)
    return {
        "hit_at_k": hit_at_k,
        "recall_at_k": recall_at_k,
        "mrr": mrr,
        "ndcg": ndcg,
        "context_precision": context_precision,
        "context_recall": context_recall,
    }


def reciprocal_rank(expected: set[str], ranked: list[str]) -> float:
    for index, chunk_id in enumerate(ranked, start=1):
        if chunk_id in expected:
            return 1.0 / index
    return 0.0


def ndcg_at_k(expected: set[str], ranked: list[str], k: int) -> float:
    dcg = 0.0
    for index, chunk_id in enumerate(ranked[:k], start=1):
        if chunk_id in expected:
            dcg += 1.0 / math.log2(index + 1)
    ideal_hits = min(len(expected), k)
    idcg = sum(1.0 / math.log2(index + 1) for index in range(1, ideal_hits + 1))
    return dcg / idcg if idcg else 1.0


def compute_case_metrics(case: dict[str, Any], evaluation: dict[str, Any], thresholds: dict[str, float] | None = None) -> MetricResult:
    thresholds = thresholds or {}
    expected_chunks = normalize_chunk_ids(case.get("expectedChunkIds"))
    retrieved_chunks = normalize_chunk_ids(evaluation.get("retrievedChunkIds"))
    final_chunks = normalize_chunk_ids(evaluation.get("finalChunkIds"))
    metrics = compute_retrieval_metrics(expected_chunks, retrieved_chunks, final_chunks)
    if not expected_chunks:
        metrics["retrieval_ground_truth_missing"] = True

    expected_route = case.get("expectedRoute")
    actual_route = evaluation.get("routeDecision")
    if expected_route:
        metrics["route_accuracy"] = 1.0 if expected_route == actual_route else 0.0
    else:
        metrics["route_ground_truth_missing"] = True

    expected_knowledge_bases = case.get("expectedKnowledgeBaseIds")
    if expected_knowledge_bases is not None and expected_knowledge_bases != "":
        metrics.update(compute_knowledge_base_routing_metrics(
            normalize_entity_ids(expected_knowledge_bases),
            normalize_entity_ids(evaluation.get("selectedKnowledgeBaseIds")),
        ))
    else:
        metrics["knowledge_base_ground_truth_missing"] = True
    metrics["latency_ms"] = float(evaluation.get("latencyMs") or 0)
    metrics["token_usage"] = float(evaluation.get("tokenUsage") or 0)

    pass_flag = not evaluation.get("errorMessage") and route_aware_pass(case, metrics, thresholds)
    return MetricResult(metrics=metrics, pass_flag=pass_flag)


def route_aware_pass(case: dict[str, Any], metrics: dict[str, Any], thresholds: dict[str, float] | None = None) -> bool:
    thresholds = thresholds or {}
    expected_route = case.get("expectedRoute")
    # 只校验实际产出的指标：缺基准时对应指标不存在，不参与也不豁免其他门槛
    required = ["route_accuracy"] if expected_route else []
    required.extend(key for key in (
        "knowledge_base_route_exact_match",
        "knowledge_base_precision",
        "knowledge_base_recall",
    ) if key in metrics)
    route_kind = expected_route or "LOCAL_KB"
    if route_kind == "LOCAL_KB":
        candidates = ["hit_at_k", "context_recall", "faithfulness", "answer_correctness", "ragas_context_recall"]
    elif route_kind in {"NO_ANSWER", "TICKET_ESCALATION"}:
        candidates = ["answer_correctness"]
    else:
        candidates = []
    required.extend(key for key in candidates if key in metrics)

    return all(float(metrics.get(key, -1.0) or 0.0) >= thresholds.get(key, 0.0) for key in required)


def aggregate_metrics(case_metrics: list[dict[str, float | int | bool]]) -> dict[str, float]:
    if not case_metrics:
        return {}
    numeric_keys = {
        key
        for metric in case_metrics
        for key, value in metric.items()
        if isinstance(value, (int, float)) and not isinstance(value, bool)
    }
    return {
        key: sum(float(metric[key]) for metric in case_metrics if key in metric) / sum(1 for metric in case_metrics if key in metric)
        for key in sorted(numeric_keys)
    }


def threshold_result(aggregate: dict[str, float], thresholds: dict[str, float]) -> dict[str, Any]:
    failures = []
    for key, expected in thresholds.items():
        if key == "max_latency_ms":
            if "latency_ms" in aggregate and aggregate.get("latency_ms", 0.0) > expected:
                failures.append({"metric": key, "actual": aggregate.get("latency_ms"), "expected": expected})
        elif key in aggregate and aggregate.get(key, 0.0) < expected:
            failures.append({"metric": key, "actual": aggregate.get(key), "expected": expected})
    return {"passed": not failures, "failures": failures}
