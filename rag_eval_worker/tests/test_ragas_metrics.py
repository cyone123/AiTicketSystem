import pytest

from rag_eval_worker.config import RagEvalConfigError, WorkerConfig, evaluator_snapshot, validate_ragas_config
from rag_eval_worker.ragas_metrics import compute_optional_ragas_metrics


def configured_worker() -> WorkerConfig:
    return WorkerConfig(
        ragas_judge_base_url="https://dashscope.aliyuncs.com/compatible-mode/v1",
        ragas_judge_api_key="judge-secret",
        ragas_embedding_base_url="https://dashscope.aliyuncs.com/compatible-mode/v1",
        ragas_embedding_api_key="embedding-secret",
    )


def test_validate_ragas_config_reports_missing_without_secret():
    with pytest.raises(RagEvalConfigError) as exc:
        validate_ragas_config(WorkerConfig(ragas_judge_api_key="super-secret"))
    message = str(exc.value)
    assert "RAGAS_JUDGE_BASE_URL" in message
    assert "super-secret" not in message


def test_validate_ragas_config_reports_missing_runtime(monkeypatch):
    def missing_runtime(_module_name):
        raise ModuleNotFoundError("No module named 'ragas'")

    monkeypatch.setattr("rag_eval_worker.config.import_module", missing_runtime)
    with pytest.raises(RagEvalConfigError) as exc:
        validate_ragas_config(configured_worker())
    assert "RAGAS runtime is unavailable or incompatible" in str(exc.value)
    assert "No module named 'ragas'" in str(exc.value)


def test_evaluator_snapshot_redacts_keys():
    snapshot = evaluator_snapshot(configured_worker())
    assert snapshot["judgeModel"] == "qwen-plus"
    assert snapshot["embeddingModel"] == "text-embedding-v4"
    assert snapshot["judgeBaseUrlHost"] == "dashscope.aliyuncs.com"
    assert "judge-secret" not in str(snapshot)
    assert "embedding-secret" not in str(snapshot)


def test_compute_ragas_metrics_success_with_contexts():
    case = {
        "question": "学生请假需要哪些步骤？",
        "expectedAnswer": "需要申请、审批、返校销假。",
        "expectedRoute": "LOCAL_KB",
    }
    evaluation = {
        "answer": "学生请假要先申请，经审批后执行，返校后销假。",
        "finalContexts": [{"text": "学生请假流程包括申请、审批、返校销假。"}],
    }

    def runner(_case, _evaluation, _config, include_context_metrics):
        assert include_context_metrics is True
        return {
            "faithfulness": 0.9,
            "llm_context_recall": 0.8,
            "factual_correctness": 0.7,
            "semantic_similarity": 0.9,
        }

    metrics, error = compute_optional_ragas_metrics(case, evaluation, configured_worker(), runner=runner)
    assert error is None
    assert "ragas_error" not in metrics
    assert metrics["faithfulness"] == 0.9
    assert metrics["ragas_context_recall"] == 0.8
    assert metrics["answer_correctness"] == pytest.approx(0.75)


def test_no_answer_case_skips_context_metrics():
    case = {
        "question": "今天午餐有什么菜？",
        "expectedAnswer": "知识库不包含实时食堂菜单，应说明无法确认。",
        "expectedRoute": "NO_ANSWER",
    }
    evaluation = {"answer": "我无法从本地知识库确认今天午餐菜单。"}

    def runner(_case, _evaluation, _config, include_context_metrics):
        assert include_context_metrics is False
        return {"factual_correctness": 1.0, "semantic_similarity": 0.8}

    metrics, error = compute_optional_ragas_metrics(case, evaluation, configured_worker(), runner=runner)
    assert error is None
    assert "faithfulness" not in metrics
    assert "ragas_context_recall" not in metrics
    assert metrics["answer_correctness"] == pytest.approx(0.95)


def test_ticket_escalation_case_skips_context_metrics():
    case = {
        "question": "请创建VPN故障工单并升级服务台。",
        "expectedAnswer": "收集故障信息后创建工单，再根据工单号联系服务台。",
        "expectedRoute": "TICKET_ESCALATION",
    }
    evaluation = {"answer": "我会先收集故障信息并创建工单，再联系服务台。"}

    def runner(_case, _evaluation, _config, include_context_metrics):
        assert include_context_metrics is False
        return {"factual_correctness": 1.0, "semantic_similarity": 0.8}

    metrics, error = compute_optional_ragas_metrics(case, evaluation, configured_worker(), runner=runner)
    assert error is None
    assert "faithfulness" not in metrics
    assert "ragas_context_recall" not in metrics
    assert metrics["answer_correctness"] == pytest.approx(0.95)


def test_ragas_mode_annotated_factual_correctness_is_normalized():
    case = {
        "question": "如何重置密码？",
        "expectedAnswer": "通过服务台完成身份验证后重置。",
        "expectedRoute": "LOCAL_KB",
    }
    evaluation = {
        "answer": "请通过服务台并完成身份验证后重置密码。",
        "finalContexts": [{"text": "密码重置需要联系服务台并完成身份验证。"}],
    }

    def runner(*_args):
        return {
            "factual_correctness(mode=f1)": 0.8,
            "semantic_similarity": 0.9,
            "faithfulness": 0.9,
            "context_recall": 0.8,
        }

    metrics, error = compute_optional_ragas_metrics(case, evaluation, configured_worker(), runner=runner)
    assert error is None
    assert metrics["answer_correctness"] == pytest.approx(0.825)


def test_case_ragas_exception_isolated():
    case = {
        "question": "学生请假需要哪些步骤？",
        "expectedAnswer": "需要申请、审批、返校销假。",
        "expectedRoute": "LOCAL_KB",
    }
    evaluation = {
        "answer": "学生请假要先申请。",
        "finalContexts": [{"text": "学生请假流程包括申请、审批、返校销假。"}],
    }

    def runner(*_args):
        raise RuntimeError("judge failed with Bearer secret-token")

    metrics, error = compute_optional_ragas_metrics(case, evaluation, configured_worker(), runner=runner)
    assert metrics == {}
    assert error is not None
    assert "Bearer" not in error
    assert "secret-token" not in error


def test_partial_ragas_row_is_failed_closed_for_retry():
    case = {
        "question": "如何重置密码？",
        "expectedAnswer": "通过服务台完成身份验证后重置。",
        "expectedRoute": "LOCAL_KB",
    }
    evaluation = {
        "answer": "请通过服务台完成身份验证后重置。",
        "finalContexts": [{"text": "密码重置需要联系服务台并完成身份验证。"}],
    }

    metrics, error = compute_optional_ragas_metrics(
        case,
        evaluation,
        configured_worker(),
        runner=lambda *_args: {
            "ragas_context_recall": 0.8,
            "factual_correctness": 0.8,
            "semantic_similarity": 0.9,
        },
    )

    assert metrics == {}
    assert error is not None
    assert "faithfulness" in error
