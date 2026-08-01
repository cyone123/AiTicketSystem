import pytest

from rag_eval_worker.client import BackendClient, BackendError
from rag_eval_worker.config import WorkerConfig


class FakeResponse:
    def __init__(self, payload, status_error=None):
        self.payload = payload
        self.status_error = status_error

    def raise_for_status(self):
        if self.status_error:
            raise self.status_error

    def json(self):
        return self.payload


def test_claim_run_posts_worker_identity(monkeypatch):
    calls = []

    def fake_request(method, url, headers, timeout, **kwargs):
        calls.append((method, url, headers, kwargs))
        return FakeResponse({"code": 1, "data": {"id": 7}})

    monkeypatch.setattr("requests.request", fake_request)
    client = BackendClient(WorkerConfig(backend_url="http://backend", worker_token="token", worker_id="w1"))
    assert client.claim_run()["id"] == 7
    assert calls[0][0] == "POST"
    assert calls[0][1] == "http://backend/rag-evaluation/worker/runs/claim"
    assert calls[0][2]["X-RAG-EVAL-WORKER-TOKEN"] == "token"
    assert calls[0][3]["json"]["workerId"] == "w1"


def test_backend_error_on_code_zero(monkeypatch):
    def fake_request(*args, **kwargs):
        return FakeResponse({"code": 0, "message": "bad"})

    monkeypatch.setattr("requests.request", fake_request)
    client = BackendClient(WorkerConfig())
    with pytest.raises(BackendError):
        client.claim_run()


def test_evaluate_case_sends_claimed_run_prompt_snapshot(monkeypatch):
    calls = []

    def fake_request(method, url, headers, timeout, **kwargs):
        calls.append((method, url, kwargs))
        return FakeResponse({"code": 1, "data": {"answer": "ok"}})

    monkeypatch.setattr("requests.request", fake_request)
    client = BackendClient(WorkerConfig(backend_url="http://backend"))

    result = client.evaluate_case(
        {"id": 11, "question": "question"},
        "model-a",
        7,
        "frozen prompt",
    )

    assert result["answer"] == "ok"
    assert calls[0][0] == "POST"
    assert calls[0][1] == "http://backend/rag-evaluation/worker/evaluate"
    assert calls[0][2]["json"] == {
        "runId": 7,
        "caseId": 11,
        "question": "question",
        "modelId": "model-a",
        "systemPrompt": "frozen prompt",
    }
