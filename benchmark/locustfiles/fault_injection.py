"""Chat fault injection with benchmark control-plane orchestration."""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Any

import gevent
import requests
from locust import events, task
from locust.runners import WorkerRunner

from benchmark.common.api import ControlPlane
from benchmark.common.artifacts import write_json_atomic
from benchmark.common.config import (
    AuthConfig,
    CommonConfig,
    FaultConfig,
    ensure_safe_artifact_name,
    env_str,
)
from benchmark.common.locust_runtime import ChatBenchmarkUser


_CONTROL: ControlPlane | None = None
_RECOVERY_JOB: Any | None = None
_START_SNAPSHOT: dict[str, Any] = {}


def _is_control_owner(environment: Any) -> bool:
    # Distributed workers generate traffic; the master alone mutates global
    # fault state and writes the final artifact.
    return not isinstance(environment.runner, WorkerRunner)


def _base_url(environment: Any) -> str:
    configured = env_str("BENCHMARK_BASE_URL", "")
    host = configured or getattr(environment, "host", None) or getattr(
        environment.parsed_options, "host", ""
    )
    if not host:
        raise RuntimeError("set --host or BENCHMARK_BASE_URL for fault injection")
    return host.rstrip("/")


@events.test_start.add_listener
def configure_faults(environment: Any, **_: Any) -> None:
    global _CONTROL, _RECOVERY_JOB, _START_SNAPSHOT
    if not _is_control_owner(environment):
        return

    common = CommonConfig.from_env()
    fault = FaultConfig.from_env()
    session = requests.Session()
    _CONTROL = ControlPlane(
        session,
        _base_url(environment),
        AuthConfig.from_env(admin=True),
        timeout=common.timeout,
        experiment_id=common.experiment_id,
    )
    _CONTROL.login()

    if fault.reset_mock_to_profile:
        _CONTROL.reset_mock(fault.model_id)
        if fault.fallback_model_id != fault.model_id:
            _CONTROL.reset_mock(fault.fallback_model_id)
    _CONTROL.reset_resilience(fault.model_id)
    if fault.fallback_model_id != fault.model_id:
        _CONTROL.reset_resilience(fault.fallback_model_id)
    applied = _CONTROL.patch_mock(fault.model_id, fault.initial_policy)
    _START_SNAPSHOT = {
        "capturedAt": datetime.now(timezone.utc).isoformat(),
        "initialPolicy": applied,
        "primaryResilience": _CONTROL.get_resilience(fault.model_id),
        "fallbackResilience": _CONTROL.get_resilience(fault.fallback_model_id),
    }

    if fault.recovery_after_seconds > 0:
        _RECOVERY_JOB = gevent.spawn_later(
            fault.recovery_after_seconds,
            _CONTROL.patch_mock,
            fault.model_id,
            fault.recovery_policy,
        )


@events.test_stop.add_listener
def export_fault_snapshot(environment: Any, **_: Any) -> None:
    global _RECOVERY_JOB
    if not _is_control_owner(environment) or _CONTROL is None:
        return
    common = CommonConfig.from_env()
    fault = FaultConfig.from_env()
    payload = {
        "schemaVersion": 1,
        "experimentId": common.experiment_id,
        "started": _START_SNAPSHOT,
        "capturedAt": datetime.now(timezone.utc).isoformat(),
        "primaryPolicy": _CONTROL.get_mock(fault.model_id),
        "primaryResilience": _CONTROL.get_resilience(fault.model_id),
        "fallbackPolicy": _CONTROL.get_mock(fault.fallback_model_id),
        "fallbackResilience": _CONTROL.get_resilience(fault.fallback_model_id),
    }
    filename = ensure_safe_artifact_name(common.experiment_id) + "-resilience.json"
    write_json_atomic(common.output_dir / filename, payload)
    if _RECOVERY_JOB is not None and not _RECOVERY_JOB.ready():
        _RECOVERY_JOB.kill()
    _RECOVERY_JOB = None


class FaultInjectionChatUser(ChatBenchmarkUser):
    chat_model_variable = "BENCHMARK_FAULT_MODEL_ID"

    @task
    def chat_under_fault(self) -> None:
        self.perform_chat()
