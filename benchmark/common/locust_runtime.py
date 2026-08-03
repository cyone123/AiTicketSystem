from __future__ import annotations

import itertools
import random
import time
from typing import Any

from locust import HttpUser, between
from locust.exception import StopUser

from .api import ApiContractError, LoginIdentity, parse_login, parse_result
from .config import AuthConfig, ChatConfig, CommonConfig
from .sse import StreamObservation, response_chunks, validate_observation


_SESSION_SEQUENCE = itertools.count()
RESULT_WITHOUT_DATA = object()


def new_numeric_session_id() -> str:
    """Return a process-unique, digits-only session id suitable for memoryId."""

    return f"{time.time_ns()}{next(_SESSION_SEQUENCE) % 1_000_000:06d}"


def fire_metric(
    environment: Any,
    *,
    request_type: str,
    name: str,
    response_time_ms: float,
    response_length: int = 0,
    exception: Exception | None = None,
    context: dict[str, Any] | None = None,
) -> None:
    environment.events.request.fire(
        request_type=request_type,
        name=name,
        response_time=response_time_ms,
        response_length=response_length,
        exception=exception,
        context=context or {},
    )


class AuthenticatedBenchmarkUser(HttpUser):
    abstract = True
    wait_time = between(0.2, 1.0)

    common_config: CommonConfig
    auth_config: AuthConfig
    identity: LoginIdentity

    def on_start(self) -> None:
        self.common_config = CommonConfig.from_env()
        self.auth_config = AuthConfig.from_env()
        self.client.headers.update(self.common_config.experiment_headers)
        try:
            with self.client.post(
                "/user/login",
                json={
                    "username": self.auth_config.username,
                    "password": self.auth_config.password,
                },
                name="/user/login",
                catch_response=True,
                timeout=self.common_config.timeout,
            ) as response:
                try:
                    self.identity = parse_login(response)
                except ApiContractError as exc:
                    response.failure(str(exc))
                    raise StopUser() from exc
                response.success()
            self.client.headers.update(
                {
                    "Authorization": self.auth_config.authorization_value(self.identity.token),
                    **self.common_config.experiment_headers,
                }
            )
        except StopUser:
            raise
        except Exception as exc:
            raise StopUser() from exc

    def result_request(
        self,
        method: str,
        path: str,
        *,
        name: str,
        require_data: bool = False,
        **kwargs: Any,
    ) -> Any | None:
        with self.client.request(
            method,
            path,
            name=name,
            catch_response=True,
            timeout=self.common_config.timeout,
            **kwargs,
        ) as response:
            try:
                data = parse_result(response, require_data=require_data)
            except ApiContractError as exc:
                response.failure(str(exc))
                return None
            response.success()
            return RESULT_WITHOUT_DATA if data is None else data


class ChatBenchmarkUser(AuthenticatedBenchmarkUser):
    abstract = True
    chat_model_variable = "BENCHMARK_CHAT_MODEL_ID"

    chat_config: ChatConfig
    session_id: str
    memory_id: str

    def on_start(self) -> None:
        super().on_start()
        self.chat_config = ChatConfig.from_env(model_variable=self.chat_model_variable)
        self.session_id = new_numeric_session_id()
        self.memory_id = f"{self.identity.user_id}:{self.session_id}"
        created = self.result_request(
            "POST",
            "/session/new",
            name="/session/new",
            json={"id": self.session_id, "userId": self.identity.user_id},
        )
        if created is None:
            raise StopUser()

    def perform_chat(self) -> StreamObservation | None:
        message = random.choice(self.chat_config.messages)
        started_at = time.perf_counter()
        first_at: float | None = None
        closed_at = started_at
        body_bytes = 0
        chunk_count = 0
        captured = bytearray()
        stream_error: Exception | None = None

        with self.client.get(
            "/chat",
            params={
                "memoryId": self.memory_id,
                "userMessage": message,
                "modelId": self.chat_config.model_id,
            },
            headers=self.common_config.experiment_headers,
            name="/chat [headers]",
            catch_response=True,
            stream=True,
            timeout=self.common_config.timeout,
        ) as response:
            if response.status_code < 200 or response.status_code >= 300:
                stream_error = RuntimeError(f"HTTP {response.status_code}")
            else:
                try:
                    for chunk in response_chunks(response):
                        if not chunk:
                            continue
                        now = time.perf_counter()
                        if first_at is None:
                            first_at = now
                        chunk_count += 1
                        body_bytes += len(chunk)
                        room = self.chat_config.maximum_capture_bytes - len(captured)
                        if room > 0:
                            captured.extend(chunk[:room])
                except Exception as exc:  # requests wraps broken streams by transport
                    stream_error = exc
            closed_at = time.perf_counter()
            observation = StreamObservation(
                ttft_ms=None if first_at is None else (first_at - started_at) * 1000,
                close_ms=(closed_at - started_at) * 1000,
                body_bytes=body_bytes,
                chunks=chunk_count,
                captured_body=bytes(captured),
            )
            if stream_error is None:
                try:
                    validate_observation(
                        observation,
                        minimum_body_bytes=self.chat_config.minimum_body_bytes,
                        expected_substring=self.chat_config.expected_substring,
                    )
                except ValueError as exc:
                    stream_error = exc

            if stream_error is None:
                response.success()
            else:
                response.failure(str(stream_error))

        metric_context = {
            "experiment_id": self.common_config.experiment_id,
            "model_id": self.chat_config.model_id,
            "session_id": self.session_id,
        }
        ttft_error = stream_error if first_at is None else None
        fire_metric(
            self.environment,
            request_type="SSE",
            name="/chat TTFT",
            response_time_ms=(closed_at - started_at) * 1000
            if first_at is None
            else (first_at - started_at) * 1000,
            response_length=0,
            exception=ttft_error,
            context=metric_context,
        )
        fire_metric(
            self.environment,
            request_type="SSE",
            name="/chat stream-close",
            response_time_ms=(closed_at - started_at) * 1000,
            response_length=body_bytes,
            exception=stream_error,
            context=metric_context,
        )
        return observation if stream_error is None else None
