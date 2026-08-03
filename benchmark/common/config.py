from __future__ import annotations

import json
import os
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Mapping


class ConfigError(ValueError):
    """Raised before a run when an environment variable is malformed."""


def env_str(name: str, default: str | None = None, *, required: bool = False) -> str:
    value = os.getenv(name, default)
    if value is None or (required and not value.strip()):
        raise ConfigError(f"missing required environment variable: {name}")
    return value.strip()


def env_int(name: str, default: int, *, minimum: int | None = None) -> int:
    raw = env_str(name, str(default))
    try:
        value = int(raw)
    except ValueError as exc:
        raise ConfigError(f"{name} must be an integer, got {raw!r}") from exc
    if minimum is not None and value < minimum:
        raise ConfigError(f"{name} must be >= {minimum}, got {value}")
    return value


def env_float(name: str, default: float, *, minimum: float | None = None) -> float:
    raw = env_str(name, str(default))
    try:
        value = float(raw)
    except ValueError as exc:
        raise ConfigError(f"{name} must be a number, got {raw!r}") from exc
    if minimum is not None and value < minimum:
        raise ConfigError(f"{name} must be >= {minimum}, got {value}")
    return value


def env_bool(name: str, default: bool = False) -> bool:
    raw = env_str(name, str(default)).lower()
    if raw in {"1", "true", "yes", "on"}:
        return True
    if raw in {"0", "false", "no", "off"}:
        return False
    raise ConfigError(f"{name} must be true/false, got {raw!r}")


def env_csv(name: str, default: str = "") -> tuple[str, ...]:
    return tuple(part.strip() for part in env_str(name, default).split(",") if part.strip())


def env_json_object(name: str, default: str = "{}") -> dict[str, Any]:
    raw = env_str(name, default)
    try:
        value = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise ConfigError(f"{name} must contain valid JSON: {exc}") from exc
    if not isinstance(value, dict):
        raise ConfigError(f"{name} must contain a JSON object")
    return value


def parse_load_stages(raw: str) -> tuple[tuple[int, float], ...]:
    """Parse `users:duration_seconds` pairs used by the reusable step shape."""

    stages: list[tuple[int, float]] = []
    for item in raw.split(","):
        item = item.strip()
        if not item:
            continue
        try:
            users_raw, duration_raw = item.split(":", 1)
            users = int(users_raw)
            duration = float(duration_raw)
        except ValueError as exc:
            raise ConfigError(
                "BENCHMARK_LOAD_STAGES must use users:seconds pairs, e.g. 5:600,10:600"
            ) from exc
        if users < 1 or duration <= 0:
            raise ConfigError("load-stage users and duration must both be positive")
        stages.append((users, duration))
    if not stages:
        raise ConfigError("BENCHMARK_LOAD_STAGES must contain at least one stage")
    return tuple(stages)


@dataclass(frozen=True)
class AuthConfig:
    username: str
    password: str
    authorization_prefix: str = ""

    @classmethod
    def from_env(cls, *, admin: bool = False) -> "AuthConfig":
        prefix = "BENCHMARK_ADMIN_" if admin else "BENCHMARK_"
        return cls(
            username=env_str(prefix + "USERNAME", "admin"),
            password=env_str(prefix + "PASSWORD", "123456"),
            authorization_prefix=env_str("BENCHMARK_AUTHORIZATION_PREFIX", ""),
        )

    def authorization_value(self, token: str) -> str:
        return f"{self.authorization_prefix}{token}"


@dataclass(frozen=True)
class CommonConfig:
    experiment_id: str
    connect_timeout_seconds: float
    read_timeout_seconds: float
    output_dir: Path

    @classmethod
    def from_env(cls) -> "CommonConfig":
        return cls(
            experiment_id=env_str("BENCHMARK_EXPERIMENT_ID", "local-benchmark"),
            connect_timeout_seconds=env_float(
                "BENCHMARK_CONNECT_TIMEOUT_SECONDS", 5.0, minimum=0.1
            ),
            read_timeout_seconds=env_float(
                "BENCHMARK_READ_TIMEOUT_SECONDS", 15.0, minimum=0.1
            ),
            output_dir=Path(env_str("BENCHMARK_OUTPUT_DIR", "benchmark/results")),
        )

    @property
    def timeout(self) -> tuple[float, float]:
        return self.connect_timeout_seconds, self.read_timeout_seconds

    @property
    def experiment_headers(self) -> dict[str, str]:
        return {"X-Benchmark-Experiment-Id": self.experiment_id}


@dataclass(frozen=True)
class ChatConfig:
    model_id: str
    messages: tuple[str, ...]
    expected_substring: str
    minimum_body_bytes: int
    maximum_capture_bytes: int

    @classmethod
    def from_env(cls, *, model_variable: str = "BENCHMARK_CHAT_MODEL_ID") -> "ChatConfig":
        raw_messages = env_str(
            "BENCHMARK_CHAT_MESSAGES",
            "如何重置企业邮箱密码？|VPN 无法连接应该如何排查？|请概括差旅报销流程。",
        )
        messages = tuple(item.strip() for item in raw_messages.split("|") if item.strip())
        if not messages:
            raise ConfigError("BENCHMARK_CHAT_MESSAGES must contain at least one message")
        return cls(
            model_id=env_str(model_variable, "default"),
            messages=messages,
            expected_substring=env_str("BENCHMARK_CHAT_EXPECTED_SUBSTRING", ""),
            minimum_body_bytes=env_int("BENCHMARK_CHAT_MINIMUM_BODY_BYTES", 1, minimum=1),
            maximum_capture_bytes=env_int(
                "BENCHMARK_CHAT_MAXIMUM_CAPTURE_BYTES", 1_048_576, minimum=1
            ),
        )


@dataclass(frozen=True)
class FaultConfig:
    model_id: str
    fallback_model_id: str
    initial_policy: Mapping[str, Any]
    recovery_after_seconds: float
    recovery_policy: Mapping[str, Any]
    reset_mock_to_profile: bool

    @classmethod
    def from_env(cls) -> "FaultConfig":
        initial = env_json_object(
            "BENCHMARK_FAULT_INITIAL_POLICY",
            '{"mode":"FAILURE","failureRate":1.0,"failAfterTokens":0,"resetSequence":true}',
        )
        recovery = env_json_object(
            "BENCHMARK_FAULT_RECOVERY_POLICY",
            '{"mode":"HEALTHY","failureRate":0.0,"hang":false,"resetSequence":false}',
        )
        return cls(
            model_id=env_str("BENCHMARK_FAULT_MODEL_ID", "fault-injection"),
            fallback_model_id=env_str("BENCHMARK_FAULT_FALLBACK_MODEL_ID", "default"),
            initial_policy=initial,
            recovery_after_seconds=env_float(
                "BENCHMARK_FAULT_RECOVERY_AFTER_SECONDS", 0.0, minimum=0.0
            ),
            recovery_policy=recovery,
            reset_mock_to_profile=env_bool("BENCHMARK_FAULT_RESET_MOCK_TO_PROFILE", True),
        )


def ensure_safe_artifact_name(value: str) -> str:
    safe = "".join(ch if ch.isalnum() or ch in "-_." else "_" for ch in value)
    return safe or "benchmark"
