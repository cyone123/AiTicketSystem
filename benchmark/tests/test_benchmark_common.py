from __future__ import annotations

import json
from pathlib import Path

import pytest

from benchmark.common.api import ApiContractError, ControlPlane, parse_login, parse_result
from benchmark.common.artifacts import write_json_atomic
from benchmark.common.config import (
    AuthConfig,
    ConfigError,
    FaultConfig,
    ensure_safe_artifact_name,
    env_bool,
    env_int,
    env_json_object,
    parse_load_stages,
)
from benchmark.common.sse import observe_chunks, response_chunks, validate_observation


class FakeResponse:
    def __init__(self, payload, status_code=200):
        self.payload = payload
        self.status_code = status_code

    def json(self):
        return self.payload


class FakeSession:
    def __init__(self, responses):
        self.responses = iter(responses)
        self.calls = []
        self.headers = {}

    def request(self, method, url, **kwargs):
        self.calls.append((method, url, kwargs))
        return next(self.responses)

    def post(self, url, **kwargs):
        return self.request("POST", url, **kwargs)


def test_result_contract_rejects_http_200_business_error():
    with pytest.raises(ApiContractError, match=r"Result.code=0: conflict"):
        parse_result(FakeResponse({"code": 0, "message": "conflict"}))


def test_result_contract_requires_data_when_requested():
    assert parse_result(FakeResponse({"code": 1, "data": {"value": 2}}), require_data=True) == {
        "value": 2
    }
    with pytest.raises(ApiContractError, match="has no data"):
        parse_result(FakeResponse({"code": 1}), require_data=True)


def test_parse_login_and_control_plane_headers():
    login = FakeResponse(
        {
            "code": 1,
            "data": {"userId": 7, "username": "admin", "role": "admin", "token": "jwt"},
        }
    )
    reset = FakeResponse({"code": 1, "data": {"modelId": "fault"}})
    session = FakeSession([login, reset])
    control = ControlPlane(
        session,
        "http://localhost:8080/",
        AuthConfig("admin", "pw", authorization_prefix="Bearer "),
        timeout=(1, 2),
        experiment_id="exp-1",
    )
    identity = control.login()
    assert identity.user_id == 7
    assert session.headers == {
        "Authorization": "Bearer jwt",
        "X-Benchmark-Experiment-Id": "exp-1",
    }
    assert control.reset_resilience("fault") == {"modelId": "fault"}
    assert session.calls[-1][1].endswith("/benchmark/resilience/models/fault/reset")


def test_observe_and_validate_stream_metrics():
    moments = iter([0.125, 0.500])
    observed = observe_chunks(
        [b"", b"mock-", "token"],
        started_at=0.0,
        clock=lambda: next(moments),
        maximum_capture_bytes=1024,
    )
    assert observed.ttft_ms == pytest.approx(125)
    assert observed.close_ms == pytest.approx(500)
    assert observed.body_bytes == 10
    assert observed.chunks == 2
    validate_observation(observed, minimum_body_bytes=5, expected_substring="mock-token")


def test_response_chunks_requests_unbuffered_transfer_chunks():
    class StreamingResponse:
        def __init__(self):
            self.chunk_size = "not-called"

        def iter_content(self, *, chunk_size):
            self.chunk_size = chunk_size
            yield b"first-network-chunk"
            yield b"second-network-chunk"

    response = StreamingResponse()
    assert list(response_chunks(response)) == [b"first-network-chunk", b"second-network-chunk"]
    assert response.chunk_size is None


def test_stream_validation_detects_empty_and_internal_sentinel():
    empty = observe_chunks([], started_at=0.0, clock=lambda: 0.1)
    with pytest.raises(ValueError, match="before producing"):
        validate_observation(empty, minimum_body_bytes=1)

    moments = iter([0.1, 0.2])
    leaked = observe_chunks(
        [b"answer __TOKEN_USAGE__3"], started_at=0.0, clock=lambda: next(moments)
    )
    with pytest.raises(ValueError, match="sentinel"):
        validate_observation(leaked, minimum_body_bytes=1)


def test_environment_parsing_is_strict(monkeypatch):
    monkeypatch.setenv("TEST_INT", "0")
    with pytest.raises(ConfigError, match=">= 1"):
        env_int("TEST_INT", 2, minimum=1)
    monkeypatch.setenv("TEST_BOOL", "perhaps")
    with pytest.raises(ConfigError, match="true/false"):
        env_bool("TEST_BOOL")
    monkeypatch.setenv("TEST_JSON", "[]")
    with pytest.raises(ConfigError, match="JSON object"):
        env_json_object("TEST_JSON")


def test_load_stage_parser():
    assert parse_load_stages("5:60, 10:120,20:30.5") == (
        (5, 60.0),
        (10, 120.0),
        (20, 30.5),
    )
    with pytest.raises(ConfigError, match="users:seconds"):
        parse_load_stages("5x60")


def test_fault_defaults_and_artifact_name(monkeypatch):
    for key in tuple(__import__("os").environ):
        if key.startswith("BENCHMARK_FAULT_"):
            monkeypatch.delenv(key, raising=False)
    config = FaultConfig.from_env()
    assert config.model_id == "fault-injection"
    assert config.initial_policy["mode"] == "FAILURE"
    assert ensure_safe_artifact_name("run/one:two") == "run_one_two"


def test_atomic_json_artifact(tmp_path: Path):
    target = tmp_path / "nested" / "snapshot.json"
    write_json_atomic(target, {"中文": "ok", "count": 2})
    assert json.loads(target.read_text(encoding="utf-8")) == {"中文": "ok", "count": 2}
    assert not target.with_suffix(".json.tmp").exists()
