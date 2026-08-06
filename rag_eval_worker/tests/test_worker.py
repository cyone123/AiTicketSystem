from rag_eval_worker.config import WorkerConfig
from rag_eval_worker.metrics import MetricResult
from rag_eval_worker.worker import run_once


class RecordingClient:
    def __init__(self):
        self.config = WorkerConfig(enable_ragas=False)
        self.evaluate_calls = []
        self.completed = False

    def claim_run(self):
        return {
            "id": 7,
            "modelId": "model-a",
            "promptSnapshot": "claimed frozen prompt",
        }

    def load_cases(self, run_id):
        assert run_id == 7
        return [{"id": 11, "question": "question"}]

    def evaluate_case(self, case, model_id, run_id, prompt_snapshot):
        self.evaluate_calls.append((case, model_id, run_id, prompt_snapshot))
        return {"answer": "answer"}

    def publish_result(self, payload):
        return payload

    def complete_run(self, *args):
        self.completed = True

    def fail_run(self, run_id, error_message):
        raise AssertionError(f"Unexpected run failure: {run_id}: {error_message}")


def test_run_once_uses_prompt_snapshot_from_claimed_run(monkeypatch):
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_case_metrics",
        lambda case, evaluation: MetricResult(metrics={}, pass_flag=True),
    )
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_optional_ragas_metrics",
        lambda case, evaluation, config: ({}, None),
    )
    monkeypatch.setattr("rag_eval_worker.worker.route_aware_pass", lambda *args: True)
    client = RecordingClient()

    assert run_once(client) is True

    assert client.evaluate_calls == [
        (
            {"id": 11, "question": "question"},
            "model-a",
            7,
            "claimed frozen prompt",
        )
    ]
    assert client.completed is True


class ConcurrentRecordingClient(RecordingClient):
    def __init__(self):
        super().__init__()
        self.config = WorkerConfig(enable_ragas=False, case_concurrency=2)
        self.cases = [
            {"id": 11, "question": "question-1"},
            {"id": 12, "question": "question-2"},
            {"id": 13, "question": "question-3"},
            {"id": 14, "question": "question-4"},
        ]
        self.published = []

    def load_cases(self, run_id):
        return self.cases

    def publish_result(self, payload):
        self.published.append(payload)
        return payload


def test_run_once_evaluates_cases_with_configured_concurrency(monkeypatch):
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_case_metrics",
        lambda case, evaluation: MetricResult(metrics={"case_id": case["id"]}, pass_flag=True),
    )
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_optional_ragas_metrics",
        lambda case, evaluation, config: ({}, None),
    )
    monkeypatch.setattr("rag_eval_worker.worker.route_aware_pass", lambda *args: True)
    client = ConcurrentRecordingClient()

    assert run_once(client) is True

    assert {call[0]["id"] for call in client.evaluate_calls} == {11, 12, 13, 14}
    assert {payload["caseId"] for payload in client.published} == {11, 12, 13, 14}
    assert client.completed is True


class RetryRecordingClient(RecordingClient):
    def __init__(self):
        super().__init__()
        self.config = WorkerConfig(
            enable_ragas=False,
            case_retries=1,
            case_retry_delay_seconds=0,
        )
        self.attempts = 0
        self.published = []

    def evaluate_case(self, case, model_id, run_id, prompt_snapshot):
        self.attempts += 1
        self.evaluate_calls.append((case, model_id, run_id, prompt_snapshot))
        if self.attempts == 1:
            return {"answer": "", "errorMessage": "transient provider failure"}
        return {"answer": "answer"}

    def publish_result(self, payload):
        self.published.append(payload)
        return payload


def test_run_once_retries_structured_case_errors(monkeypatch):
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_case_metrics",
        lambda case, evaluation: MetricResult(metrics={}, pass_flag=True),
    )
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_optional_ragas_metrics",
        lambda case, evaluation, config: ({}, None),
    )
    monkeypatch.setattr("rag_eval_worker.worker.route_aware_pass", lambda *args: True)
    client = RetryRecordingClient()

    assert run_once(client) is True

    assert client.attempts == 2
    assert len(client.published) == 1
    assert client.published[0]["errorMessage"] is None


class RagasRetryRecordingClient(RecordingClient):
    def __init__(self):
        super().__init__()
        self.config = WorkerConfig(
            enable_ragas=True,
            ragas_judge_base_url="https://judge.example/v1",
            ragas_judge_api_key="judge-secret",
            ragas_embedding_base_url="https://embedding.example/v1",
            ragas_embedding_api_key="embedding-secret",
            ragas_retries=1,
            ragas_retry_delay_seconds=0,
        )
        self.published = []

    def publish_result(self, payload):
        self.published.append(payload)
        return payload


def test_run_once_retries_partial_ragas_metrics(monkeypatch):
    monkeypatch.setattr(
        "rag_eval_worker.worker.compute_case_metrics",
        lambda case, evaluation: MetricResult(metrics={}, pass_flag=True),
    )
    calls = {"count": 0}

    def fake_ragas(case, evaluation, config):
        calls["count"] += 1
        if calls["count"] == 1:
            return {}, "RAGAS metrics missing: faithfulness"
        return {"faithfulness": 0.9, "ragas_context_recall": 0.9, "answer_correctness": 0.9}, None

    monkeypatch.setattr("rag_eval_worker.worker.compute_optional_ragas_metrics", fake_ragas)
    monkeypatch.setattr("rag_eval_worker.worker.route_aware_pass", lambda *args: True)
    client = RagasRetryRecordingClient()

    assert run_once(client) is True
    assert calls["count"] == 2
    assert len(client.published) == 1
    assert client.published[0]["errorMessage"] is None
