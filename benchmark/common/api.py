from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Protocol

from .config import AuthConfig


class ResponseLike(Protocol):
    status_code: int

    def json(self) -> Any: ...


class ApiContractError(RuntimeError):
    """HTTP or Result envelope did not satisfy the backend contract."""


def parse_result(response: ResponseLike, *, require_data: bool = False) -> Any:
    if response.status_code < 200 or response.status_code >= 300:
        raise ApiContractError(f"HTTP {response.status_code}")
    try:
        payload = response.json()
    except (TypeError, ValueError) as exc:
        raise ApiContractError("response is not valid JSON") from exc
    if not isinstance(payload, dict):
        raise ApiContractError("response must be a JSON object")
    # This project deliberately reports business errors as HTTP 200/code=0.
    # Treating HTTP status alone as success would corrupt every ticket result.
    if payload.get("code") != 1:
        message = payload.get("message") or "unknown business error"
        raise ApiContractError(f"Result.code={payload.get('code')}: {message}")
    data = payload.get("data")
    if require_data and data is None:
        raise ApiContractError("successful response has no data")
    return data


@dataclass(frozen=True)
class LoginIdentity:
    user_id: int
    username: str
    role: str
    token: str


def parse_login(response: ResponseLike) -> LoginIdentity:
    data = parse_result(response, require_data=True)
    if not isinstance(data, dict):
        raise ApiContractError("login data must be an object")
    try:
        return LoginIdentity(
            user_id=int(data["userId"]),
            username=str(data["username"]),
            role=str(data["role"]),
            token=str(data["token"]),
        )
    except (KeyError, TypeError, ValueError) as exc:
        raise ApiContractError("login data is missing userId/username/role/token") from exc


class ControlPlane:
    """Small requests-compatible client for benchmark-only admin endpoints."""

    def __init__(
        self,
        session: Any,
        base_url: str,
        auth: AuthConfig,
        *,
        timeout: tuple[float, float],
        experiment_id: str,
    ) -> None:
        self.session = session
        self.base_url = base_url.rstrip("/")
        self.auth = auth
        self.timeout = timeout
        self.experiment_id = experiment_id
        self.identity: LoginIdentity | None = None

    def login(self) -> LoginIdentity:
        response = self.session.post(
            self.base_url + "/user/login",
            json={"username": self.auth.username, "password": self.auth.password},
            timeout=self.timeout,
        )
        self.identity = parse_login(response)
        self.session.headers.update(
            {
                "Authorization": self.auth.authorization_value(self.identity.token),
                "X-Benchmark-Experiment-Id": self.experiment_id,
            }
        )
        return self.identity

    def _result(self, method: str, path: str, **kwargs: Any) -> Any:
        response = self.session.request(
            method, self.base_url + path, timeout=self.timeout, **kwargs
        )
        return parse_result(response, require_data=True)

    def reset_mock(self, model_id: str) -> Mapping[str, Any]:
        return self._result("POST", f"/benchmark/mock-models/{model_id}/reset")

    def patch_mock(self, model_id: str, policy: Mapping[str, Any]) -> Mapping[str, Any]:
        return self._result(
            "PATCH", f"/benchmark/mock-models/{model_id}", json=dict(policy)
        )

    def get_mock(self, model_id: str) -> Mapping[str, Any]:
        return self._result("GET", f"/benchmark/mock-models/{model_id}")

    def reset_resilience(self, model_id: str) -> Mapping[str, Any]:
        return self._result("POST", f"/benchmark/resilience/models/{model_id}/reset")

    def get_resilience(self, model_id: str) -> Mapping[str, Any]:
        return self._result("GET", f"/benchmark/resilience/models/{model_id}")

    def upload_document(self, knowledge_base_id: int, path: Path) -> Mapping[str, Any]:
        """Upload one fresh source document through the production admin contract."""

        with path.open("rb") as stream:
            data = self._result(
                "POST",
                "/document/upload",
                params={"knowledgeBaseId": knowledge_base_id},
                files={"file": (path.name, stream, "application/octet-stream")},
            )
        if not isinstance(data, Mapping) or data.get("id") is None:
            raise ApiContractError("document upload data must contain id")
        return data

    def batch_ingest(self, document_ids: list[int | str]) -> Mapping[str, Any]:
        data = self._result(
            "POST", "/document/ingest/batch", json={"documentIds": document_ids}
        )
        if not isinstance(data, Mapping) or not data.get("batchId"):
            raise ApiContractError("batch-ingest data must contain batchId")
        return data

    def get_ingest_job(self, job_id: int | str) -> Mapping[str, Any]:
        data = self._result("GET", "/document/ingest/job", params={"jobId": job_id})
        if not isinstance(data, Mapping) or data.get("id") is None:
            raise ApiContractError("ingestion-job data must contain id")
        return data
