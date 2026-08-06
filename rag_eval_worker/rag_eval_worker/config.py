from __future__ import annotations

from dataclasses import dataclass
from importlib import import_module
import os
from pathlib import Path
from urllib.parse import urlparse
from dotenv import load_dotenv


load_dotenv(Path(__file__).resolve().parents[0] / ".env")
DEFAULT_RAGAS_METRICS = ("faithfulness", "answer_correctness", "context_recall")


class RagEvalConfigError(RuntimeError):
    pass


@dataclass(frozen=True)
class WorkerConfig:
    backend_url: str = "http://localhost:8080"
    worker_token: str = "dev-rag-eval-worker-token"
    worker_id: str = "local-worker"
    worker_version: str = "local-dev"
    enable_ragas: bool = True
    request_timeout: float = 120.0
    ragas_judge_base_url: str = ""
    ragas_judge_api_key: str = ""
    ragas_judge_model: str = "qwen-plus"
    ragas_embedding_base_url: str = ""
    ragas_embedding_api_key: str = ""
    ragas_embedding_model: str = "text-embedding-v4"
    ragas_metrics: tuple[str, ...] = DEFAULT_RAGAS_METRICS
    ragas_language: str = "zh"
    ragas_timeout_seconds: float = 120.0
    ragas_case_delay_seconds: float = 0.0
    ragas_max_workers: int = 1
    # Retry a judge/embedding metric batch after a transient provider error or
    # an incomplete RAGAS row. This is separate from case_retries because the
    # backend answer is already valid and should not be regenerated.
    ragas_retries: int = 0
    ragas_retry_delay_seconds: float = 5.0
    ragas_required: bool = True
    # Number of evaluation cases allowed to be in flight at once. Keep the
    # default conservative for existing runs; formal retrieval-only sweeps can
    # raise this when the evaluated model/provider has enough quota.
    case_concurrency: int = 1
    # Retry a structured backend evaluation that returned an error message.
    # This covers transient provider handshakes without changing the backend's
    # own model-resilience policy.
    case_retries: int = 0
    case_retry_delay_seconds: float = 2.0


def load_config() -> WorkerConfig:
    return WorkerConfig(
        backend_url=os.getenv("RAG_EVAL_BACKEND_URL", "http://localhost:8080"),
        worker_token=os.getenv("RAG_EVAL_WORKER_TOKEN", "dev-rag-eval-worker-token"),
        worker_id=os.getenv("RAG_EVAL_WORKER_ID", "local-worker"),
        worker_version=os.getenv("RAG_EVAL_WORKER_VERSION", "local-dev"),
        enable_ragas=_bool_env("RAG_EVAL_ENABLE_RAGAS", True),
        request_timeout=float(os.getenv("RAG_EVAL_REQUEST_TIMEOUT", "120")),
        ragas_judge_base_url=os.getenv("RAGAS_JUDGE_BASE_URL", ""),
        ragas_judge_api_key=os.getenv("RAGAS_JUDGE_API_KEY", ""),
        ragas_judge_model=os.getenv("RAGAS_JUDGE_MODEL", "qwen-plus"),
        ragas_embedding_base_url=os.getenv("RAGAS_EMBEDDING_BASE_URL", ""),
        ragas_embedding_api_key=os.getenv("RAGAS_EMBEDDING_API_KEY", ""),
        ragas_embedding_model=os.getenv("RAGAS_EMBEDDING_MODEL", "text-embedding-v4"),
        ragas_metrics=_metrics_env(os.getenv("RAGAS_METRICS", ",".join(DEFAULT_RAGAS_METRICS))),
        ragas_language=os.getenv("RAGAS_LANGUAGE", "zh"),
        ragas_timeout_seconds=float(os.getenv("RAGAS_TIMEOUT_SECONDS", "120")),
        ragas_case_delay_seconds=max(0.0, float(os.getenv("RAGAS_CASE_DELAY_SECONDS", "0"))),
        ragas_max_workers=max(1, int(os.getenv("RAGAS_MAX_WORKERS", "1"))),
        ragas_retries=max(0, int(os.getenv("RAGAS_RETRIES", "0"))),
        ragas_retry_delay_seconds=max(0.0, float(os.getenv("RAGAS_RETRY_DELAY_SECONDS", "5"))),
        ragas_required=_bool_env("RAGAS_REQUIRED", True),
        case_concurrency=max(1, int(os.getenv("RAG_EVAL_CASE_CONCURRENCY", "1"))),
        case_retries=max(0, int(os.getenv("RAG_EVAL_CASE_RETRIES", "0"))),
        case_retry_delay_seconds=max(0.0, float(os.getenv("RAG_EVAL_CASE_RETRY_DELAY_SECONDS", "2"))),
    )


def validate_ragas_config(config: WorkerConfig) -> None:
    if not config.enable_ragas:
        return
    missing = []
    for field_name, env_name in (
        ("ragas_judge_base_url", "RAGAS_JUDGE_BASE_URL"),
        ("ragas_judge_api_key", "RAGAS_JUDGE_API_KEY"),
        ("ragas_judge_model", "RAGAS_JUDGE_MODEL"),
        ("ragas_embedding_base_url", "RAGAS_EMBEDDING_BASE_URL"),
        ("ragas_embedding_api_key", "RAGAS_EMBEDDING_API_KEY"),
        ("ragas_embedding_model", "RAGAS_EMBEDDING_MODEL"),
    ):
        if not getattr(config, field_name):
            missing.append(env_name)
    if missing:
        raise RagEvalConfigError("Missing RAGAS configuration: " + ", ".join(missing))
    try:
        import_module("ragas")
    except Exception as exc:
        raise RagEvalConfigError(
            "RAGAS runtime is unavailable or incompatible: "
            f"{exc}. Install dependencies with the worker virtual environment: "
            "python -m pip install -r requirements.txt"
        ) from exc


def evaluator_snapshot(config: WorkerConfig) -> dict[str, object]:
    return {
        "enableRagas": config.enable_ragas,
        "required": config.ragas_required,
        "metrics": list(config.ragas_metrics),
        "judgeModel": config.ragas_judge_model,
        "judgeBaseUrlHost": _host(config.ragas_judge_base_url),
        "embeddingModel": config.ragas_embedding_model,
        "embeddingBaseUrlHost": _host(config.ragas_embedding_base_url),
        "language": config.ragas_language,
        "caseDelaySeconds": config.ragas_case_delay_seconds,
        "ragasMaxWorkers": config.ragas_max_workers,
        "ragasRetries": config.ragas_retries,
        "ragasRetryDelaySeconds": config.ragas_retry_delay_seconds,
        "caseConcurrency": config.case_concurrency,
        "caseRetries": config.case_retries,
        "caseRetryDelaySeconds": config.case_retry_delay_seconds,
        "workerVersion": config.worker_version,
    }


def _bool_env(name: str, default: bool) -> bool:
    value = os.getenv(name)
    if value is None:
        return default
    return value.lower() in {"1", "true", "yes", "y", "on"}


def _metrics_env(value: str) -> tuple[str, ...]:
    metrics = tuple(item.strip() for item in value.split(",") if item.strip())
    return metrics or DEFAULT_RAGAS_METRICS


def _host(url: str) -> str:
    if not url:
        return ""
    parsed = urlparse(url)
    return parsed.netloc or parsed.path
