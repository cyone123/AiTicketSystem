from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import logging
import time
from typing import Any

from .client import BackendClient
from .config import RagEvalConfigError, evaluator_snapshot, load_config, validate_ragas_config
from .metrics import aggregate_metrics, compute_case_metrics, route_aware_pass, threshold_result
from .ragas_metrics import compute_optional_ragas_metrics

LOG = logging.getLogger("rag_eval_worker")

DEFAULT_THRESHOLDS = {
    "hit_at_k": 0.8,
    "context_recall": 0.7,
    "faithfulness": 0.75,
    "answer_correctness": 0.70,
    "ragas_context_recall": 0.70,
    "route_accuracy": 0.9,
    "knowledge_base_route_exact_match": 0.9,
    "knowledge_base_precision": 0.9,
    "knowledge_base_recall": 0.9,
    "max_latency_ms": 30000.0,
}


def run_once(client: BackendClient) -> bool:
    run = client.claim_run()
    if not run:
        LOG.info("No pending RAG evaluation runs")
        return False

    run_id = int(run["id"])
    model_id = run["modelId"]
    prompt_snapshot = run.get("promptSnapshot")
    metrics_by_case: list[dict[str, Any]] = []
    try:
        if not isinstance(prompt_snapshot, str) or not prompt_snapshot.strip():
            raise ValueError(f"Run {run_id} has no frozen promptSnapshot")
        if client.config.enable_ragas and client.config.ragas_required:
            validate_ragas_config(client.config)
        cases = client.load_cases(run_id)
        LOG.info("Claimed run %s with %s cases", run_id, len(cases))
        if client.config.case_concurrency <= 1 or len(cases) <= 1:
            metrics_by_case = [
                _evaluate_and_publish_case(client, case, model_id, run_id, prompt_snapshot)
                for case in cases
            ]
        else:
            LOG.info(
                "Evaluating run %s with case concurrency=%s",
                run_id,
                client.config.case_concurrency,
            )
            with ThreadPoolExecutor(
                max_workers=client.config.case_concurrency,
                thread_name_prefix="rag-eval-case",
            ) as executor:
                futures = [
                    executor.submit(
                        _evaluate_and_publish_case,
                        client,
                        case,
                        model_id,
                        run_id,
                        prompt_snapshot,
                    )
                    for case in cases
                ]
                for future in as_completed(futures):
                    metrics_by_case.append(future.result())
        aggregate = aggregate_metrics(metrics_by_case)
        for flag in (
            "retrieval_ground_truth_missing",
            "route_ground_truth_missing",
            "knowledge_base_ground_truth_missing",
        ):
            missing_count = sum(1 for metric in metrics_by_case if metric.get(flag))
            if missing_count:
                aggregate[f"{flag}_count"] = float(missing_count)
        client.complete_run(run_id, aggregate, threshold_result(aggregate, DEFAULT_THRESHOLDS), evaluator_snapshot(client.config))
        LOG.info("Completed run %s", run_id)
        return True
    except RagEvalConfigError as exc:
        LOG.exception("Run %s failed because RAGAS is not configured", run_id)
        client.fail_run(run_id, str(exc))
        return False
    except Exception as exc:
        LOG.exception("Run %s failed", run_id)
        client.fail_run(run_id, str(exc))
        return False


def _evaluate_and_publish_case(
    client: BackendClient,
    case: dict[str, Any],
    model_id: str,
    run_id: int,
    prompt_snapshot: str,
) -> dict[str, Any]:
    """Evaluate and persist one case; safe to run in a worker thread.

    BackendClient deliberately uses one-shot ``requests`` calls rather than a
    shared mutable session, so each case can make independent HTTP calls. The
    result order is not part of the run contract; aggregate metrics are
    order-independent.
    """
    evaluation = _evaluate_with_retry(client, case, model_id, run_id, prompt_snapshot)
    metric_result = compute_case_metrics(case, evaluation)
    optional_metrics, ragas_error = _compute_ragas_with_retry(client, case, evaluation)
    metrics = {**metric_result.metrics, **optional_metrics}
    pass_flag = (
        not evaluation.get("errorMessage")
        and route_aware_pass(case, metrics, DEFAULT_THRESHOLDS)
        and ragas_error is None
    )
    error_message = evaluation.get("errorMessage")
    if ragas_error:
        ragas_note = "RAGAS_ERROR: " + ragas_error
        error_message = f"{error_message}; {ragas_note}" if error_message else ragas_note
    client.publish_result(
        {
            "runId": run_id,
            "caseId": case["id"],
            "traceId": evaluation.get("traceId"),
            "answer": evaluation.get("answer"),
            "metrics": json.dumps(metrics, ensure_ascii=False, sort_keys=True),
            "passFlag": pass_flag,
            "latencyMs": evaluation.get("latencyMs"),
            "tokenUsage": evaluation.get("tokenUsage"),
            "routeDecision": evaluation.get("routeDecision"),
            "selectedKnowledgeBaseIds": evaluation.get("selectedKnowledgeBaseIds"),
            "retrievedChunkIds": evaluation.get("retrievedChunkIds"),
            "finalChunkIds": evaluation.get("finalChunkIds"),
            "errorMessage": error_message,
            "reviewStatus": "PENDING",
        }
    )
    if client.config.enable_ragas and client.config.ragas_case_delay_seconds > 0:
        time.sleep(client.config.ragas_case_delay_seconds)
    return metrics


def _compute_ragas_with_retry(
    client: BackendClient,
    case: dict[str, Any],
    evaluation: dict[str, Any],
) -> tuple[dict[str, Any], str | None]:
    """Retry only the judge batch; do not regenerate an already-valid answer."""
    attempts = max(1, client.config.ragas_retries + 1)
    for attempt in range(1, attempts + 1):
        metrics, error = compute_optional_ragas_metrics(case, evaluation, client.config)
        if error is None or attempt >= attempts:
            return metrics, error
        delay = client.config.ragas_retry_delay_seconds * attempt
        LOG.warning(
            "Case %s RAGAS evaluation failed (attempt %s/%s); retrying in %.1fs: %s",
            case.get("id"),
            attempt,
            attempts,
            delay,
            str(error)[:240],
        )
        if delay > 0:
            time.sleep(delay)
    return {}, "RAGAS retry loop exhausted"


def _evaluate_with_retry(
    client: BackendClient,
    case: dict[str, Any],
    model_id: str,
    run_id: int,
    prompt_snapshot: str,
) -> dict[str, Any]:
    attempts = max(1, client.config.case_retries + 1)
    for attempt in range(1, attempts + 1):
        evaluation = client.evaluate_case(case, model_id, run_id, prompt_snapshot)
        error_message = evaluation.get("errorMessage")
        if not error_message or attempt >= attempts:
            return evaluation
        delay = client.config.case_retry_delay_seconds * attempt
        LOG.warning(
            "Case %s evaluation returned an error (attempt %s/%s); retrying in %.1fs: %s",
            case.get("id"),
            attempt,
            attempts,
            delay,
            str(error_message)[:240],
        )
        if delay > 0:
            time.sleep(delay)
    raise RuntimeError(f"Case {case.get('id')} evaluation retry loop exhausted")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--once", action="store_true", help="Claim and process at most one run")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    client = BackendClient(load_config())
    if args.once:
        run_once(client)
    else:
        while True:
            processed = run_once(client)
            if not processed:
                break


if __name__ == "__main__":
    main()
