from __future__ import annotations

from dataclasses import dataclass
from typing import Any

import requests

from .config import WorkerConfig


class BackendError(RuntimeError):
    pass


@dataclass
class BackendClient:
    config: WorkerConfig

    @property
    def headers(self) -> dict[str, str]:
        return {
            "X-RAG-EVAL-WORKER-TOKEN": self.config.worker_token,
            "Content-Type": "application/json",
        }

    def claim_run(self) -> dict[str, Any] | None:
        payload = {
            "workerId": self.config.worker_id,
            "workerVersion": self.config.worker_version,
        }
        data = self._request("POST", "/rag-evaluation/worker/runs/claim", json=payload)
        return data.get("data")

    def load_cases(self, run_id: int) -> list[dict[str, Any]]:
        data = self._request("GET", f"/rag-evaluation/worker/runs/{run_id}/cases")
        return data.get("data") or []

    def evaluate_case(
        self,
        case: dict[str, Any],
        model_id: str,
        run_id: int,
        prompt_snapshot: str,
    ) -> dict[str, Any]:
        payload = {
            "runId": run_id,
            "caseId": case.get("id"),
            "question": case.get("question"),
            "modelId": model_id,
            "systemPrompt": prompt_snapshot,
        }
        data = self._request("POST", "/rag-evaluation/worker/evaluate", json=payload)
        return data.get("data") or {}

    def publish_result(self, payload: dict[str, Any]) -> dict[str, Any]:
        data = self._request("POST", "/rag-evaluation/worker/results", json=payload)
        return data.get("data") or {}

    def complete_run(
        self,
        run_id: int,
        aggregate_metrics: dict[str, Any],
        threshold_result: dict[str, Any],
        evaluator_config_snapshot: dict[str, Any] | None = None,
    ) -> None:
        payload = {
            "aggregateMetrics": _json_text(aggregate_metrics),
            "thresholdResult": _json_text(threshold_result),
        }
        if evaluator_config_snapshot is not None:
            payload["evaluatorConfigSnapshot"] = _json_text(evaluator_config_snapshot)
        self._request("PUT", f"/rag-evaluation/worker/runs/{run_id}/complete", json=payload)

    def fail_run(self, run_id: int, error_message: str) -> None:
        self._request(
            "PUT",
            f"/rag-evaluation/worker/runs/{run_id}/fail",
            json={"errorMessage": error_message[:1000]},
        )

    def _request(self, method: str, path: str, **kwargs: Any) -> dict[str, Any]:
        url = self.config.backend_url.rstrip("/") + path
        response = requests.request(
            method,
            url,
            headers=self.headers,
            timeout=self.config.request_timeout,
            **kwargs,
        )
        response.raise_for_status()
        data = response.json()
        if data.get("code") != 1:
            raise BackendError(data.get("message") or f"Backend returned code={data.get('code')}")
        return data


def _json_text(value: dict[str, Any]) -> str:
    import json

    return json.dumps(value, ensure_ascii=False, sort_keys=True)
