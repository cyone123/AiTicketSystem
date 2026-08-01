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
