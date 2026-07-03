from rag_eval_worker.report import build_report


def test_build_report_outputs_deltas_and_gate():
    report = build_report(
        {"id": 1, "aggregateMetrics": {"hit_at_k": 0.8, "latency_ms": 100}},
        {"id": 2, "aggregateMetrics": {"hit_at_k": 0.9, "latency_ms": 120}},
        {"hit_at_k": 0.85, "max_latency_ms": 200},
    )
    assert report["metricDeltas"]["hit_at_k"] == 0.09999999999999998
    assert report["gate"]["passed"] is True
