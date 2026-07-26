from rag_eval_worker.metrics import (
    aggregate_metrics,
    compute_case_metrics,
    compute_retrieval_metrics,
    normalize_chunk_ids,
    route_aware_pass,
    threshold_result,
)


def test_normalize_chunk_ids_accepts_dict_hits():
    assert normalize_chunk_ids('[{"chunkId":"1:0"},{"chunkId":"1:1"}]') == ["1:0", "1:1"]


def test_retrieval_metrics_find_expected_chunk():
    metrics = compute_retrieval_metrics(["1:2"], ["1:0", "1:2"], ["1:2"], k=2)
    assert metrics["hit_at_k"] == 1.0
    assert metrics["recall_at_k"] == 1.0
    assert metrics["mrr"] == 0.5
    assert metrics["context_precision"] == 1.0
    assert metrics["context_recall"] == 1.0


def test_retrieval_metrics_omitted_without_ground_truth():
    assert compute_retrieval_metrics([], ["1:0"], ["1:0"]) == {}


def test_case_metrics_flag_missing_ground_truth():
    result = compute_case_metrics({}, {"retrievedChunkIds": '["1:0"]', "finalChunkIds": '["1:0"]'})
    assert result.metrics["retrieval_ground_truth_missing"] is True
    assert result.metrics["route_ground_truth_missing"] is True
    assert "hit_at_k" not in result.metrics
    assert "route_accuracy" not in result.metrics


def test_case_metrics_route_failure_fails_gate():
    case = {"expectedChunkIds": '["1:0"]', "expectedRoute": "LOCAL_KB"}
    evaluation = {"retrievedChunkIds": '["1:0"]', "finalChunkIds": '["1:0"]', "routeDecision": "NO_ANSWER"}
    result = compute_case_metrics(case, evaluation, {"hit_at_k": 1.0, "context_recall": 1.0, "route_accuracy": 1.0})
    assert result.metrics["route_accuracy"] == 0.0
    assert result.pass_flag is False


def test_aggregate_and_threshold_result():
    aggregate = aggregate_metrics([
        {"hit_at_k": 1.0, "latency_ms": 100.0},
        {"hit_at_k": 0.0, "latency_ms": 300.0},
    ])
    assert aggregate["hit_at_k"] == 0.5
    assert aggregate["latency_ms"] == 200.0
    result = threshold_result(aggregate, {"hit_at_k": 0.8, "max_latency_ms": 250})
    assert result["passed"] is False
    assert len(result["failures"]) == 1


def test_aggregate_skips_missing_ragas_metrics():
    aggregate = aggregate_metrics([
        {"answer_correctness": 0.8, "route_accuracy": 1.0},
        {"route_accuracy": 1.0},
    ])
    assert aggregate["answer_correctness"] == 0.8
    result = threshold_result(aggregate, {"faithfulness": 0.75, "answer_correctness": 0.7})
    assert result["passed"] is True
    assert result["failures"] == []


def test_route_aware_pass_uses_judge_metrics_when_present():
    case = {"expectedRoute": "LOCAL_KB"}
    metrics = {
        "route_accuracy": 1.0,
        "hit_at_k": 1.0,
        "context_recall": 1.0,
        "faithfulness": 0.8,
        "answer_correctness": 0.9,
        "ragas_context_recall": 0.85,
    }
    assert route_aware_pass(case, metrics, {"faithfulness": 0.75, "answer_correctness": 0.7, "ragas_context_recall": 0.7})
    metrics["faithfulness"] = 0.2
    assert not route_aware_pass(case, metrics, {"faithfulness": 0.75})


def test_route_aware_pass_only_gates_present_metrics():
    case = {}
    metrics = {"retrieval_ground_truth_missing": True, "route_ground_truth_missing": True, "latency_ms": 100.0}
    assert route_aware_pass(case, metrics, {"hit_at_k": 0.8, "route_accuracy": 0.9})
    metrics["hit_at_k"] = 0.0
    assert not route_aware_pass(case, metrics, {"hit_at_k": 0.8})
