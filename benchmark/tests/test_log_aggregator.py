from datetime import timezone

from benchmark.tools.log_aggregator import (
    filter_records,
    parse_iso8601,
    parse_metric_line,
    summarize,
)


def test_parse_current_chat_and_persistence_log_formats():
    chat = parse_metric_line(
        "2026-08-02T10:00:00.100+08:00 INFO [experimentId=rag-a] "
        "主对话响应指标: scene=ONLINE, requestId=req-1, userId=7, sessionId=11, "
        "requestedModelId=fault-injection, actualModelId=default, status=SUCCESS, "
        "modelAttempts=2, ttftMs=100, totalMs=400, errorMessage=null"
    )
    persistence = parse_metric_line(
        "2026-08-02 02:00:01.000 INFO AI消息附属持久化指标: "
        "operation=model_call_log, queueWaitMs=12, durationMs=4, success=false"
    )

    assert chat["type"] == "mainChat"
    assert chat["timestampUtc"] == "2026-08-02T02:00:00.100000Z"
    assert chat["fields"]["experimentId"] == "rag-a"
    assert chat["fields"]["modelAttempts"] == 2
    assert chat["fields"]["errorMessage"] is None
    assert persistence["type"] == "persistence"
    assert persistence["fields"]["success"] is False


def test_filters_support_experiment_scene_model_status_and_inclusive_window():
    records = [
        parse_metric_line(
            "2026-08-02T02:00:00Z experimentId=exp-1 主对话响应指标: "
            "scene=ONLINE, requestedModelId=a, actualModelId=b, status=SUCCESS, totalMs=10"
        ),
        parse_metric_line(
            "2026-08-02T02:01:00Z experimentId=exp-2 主对话响应指标: "
            "scene=EVALUATION, requestedModelId=c, actualModelId=c, status=FAILED, totalMs=20"
        ),
    ]
    selected = filter_records(
        records,
        experiment_id="exp-1",
        scene="online",
        model="b",
        status="success",
        start=parse_iso8601("2026-08-02T02:00:00Z"),
        end=parse_iso8601("2026-08-02T02:00:00Z"),
    )
    assert len(selected) == 1
    assert parse_iso8601(selected[0]["timestampUtc"]).tzinfo == timezone.utc


def test_summary_has_status_success_rate_and_interpolated_percentiles():
    records = []
    for index, (status, total) in enumerate((("SUCCESS", 10), ("SUCCESS", 20), ("FAILED", 30))):
        records.append({
            "type": "mainChat", "timestampUtc": f"2026-08-02T02:00:0{index}Z",
            "fields": {"status": status, "userId": 999, "totalMs": total,
                       "errorMessage": "java.util.concurrent.TimeoutException: idle" if status == "FAILED" else None},
        })
    result = summarize(records)
    assert result["count"] == 3
    assert result["statusCounts"] == {"FAILED": 1, "SUCCESS": 2}
    assert result["successRate"] == 0.666667
    assert result["errorCounts"] == {"TIMEOUT": 1}
    assert result["timeoutCount"] == 1
    assert result["observedWindowSeconds"] == 2.0
    assert result["throughputPerSecond"] == 1.5
    assert result["numericFields"]["totalMs"] == {
        "count": 3, "p50": 20, "p95": 29, "p99": 29.8,
        "mean": 20, "min": 10, "max": 30,
    }
    assert "userId" not in result["numericFields"]


def test_error_message_may_contain_commas():
    record = parse_metric_line(
        "2026-08-02T02:00:00Z 主对话响应指标: status=FAILED, totalMs=1, "
        "errorMessage=java.lang.IllegalStateException: a, b, c"
    )
    assert record["fields"]["errorMessage"] == "java.lang.IllegalStateException: a, b, c"
