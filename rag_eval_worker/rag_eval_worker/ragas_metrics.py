from __future__ import annotations

import math
import re
from typing import Any, Callable

from .config import RagEvalConfigError, WorkerConfig, validate_ragas_config

RagasRunner = Callable[[dict[str, Any], dict[str, Any], WorkerConfig, bool], dict[str, Any]]


def compute_optional_ragas_metrics(
    case: dict[str, Any],
    evaluation: dict[str, Any],
    config: WorkerConfig,
    runner: RagasRunner | None = None,
) -> dict[str, Any]:
    if not config.enable_ragas:
        return {}

    try:
        validate_ragas_config(config)
        if not _has_required_fields(case, evaluation):
            raise RagEvalConfigError("RAGAS case input missing question, answer, or expected answer")

        include_context_metrics = case.get("expectedRoute") != "NO_ANSWER"
        if include_context_metrics and not _context_texts(evaluation):
            raise RagEvalConfigError("RAGAS context metrics require finalContexts or retrievedContexts text")

        raw = (runner or _run_ragas)(case, evaluation, config, include_context_metrics)
        return _normalize_scores(raw, include_context_metrics)
    except Exception as exc:
        return {
            "ragas_error": 1.0,
            "ragas_error_message": _safe_error(exc),
        }


def _run_ragas(case: dict[str, Any], evaluation: dict[str, Any], config: WorkerConfig, include_context_metrics: bool) -> dict[str, Any]:
    question = str(case.get("question") or "")
    answer = str(evaluation.get("answer") or "")
    reference = str(case.get("expectedAnswer") or "")
    contexts = _context_texts(evaluation)

    metric_objects = _new_ragas_metric_objects(config, include_context_metrics)
    llm, embeddings = _new_ragas_models(config)

    try:
        from ragas import EvaluationDataset, evaluate

        dataset = EvaluationDataset.from_list([
            {
                "user_input": question,
                "response": answer,
                "retrieved_contexts": contexts,
                "reference": reference,
            }
        ])
        result = evaluate(dataset=dataset, metrics=metric_objects, llm=llm, embeddings=embeddings)
    except Exception:
        from datasets import Dataset
        from ragas import evaluate

        dataset = Dataset.from_dict(
            {
                "question": [question],
                "answer": [answer],
                "contexts": [contexts],
                "ground_truth": [reference],
            }
        )
        result = evaluate(dataset, metrics=metric_objects, llm=llm, embeddings=embeddings)

    return _result_row(result)


def _new_ragas_models(config: WorkerConfig) -> tuple[Any, Any]:
    from langchain_openai import ChatOpenAI, OpenAIEmbeddings
    from ragas.embeddings import LangchainEmbeddingsWrapper
    from ragas.llms import LangchainLLMWrapper

    judge = ChatOpenAI(
        model=config.ragas_judge_model,
        openai_api_base=config.ragas_judge_base_url,
        openai_api_key=config.ragas_judge_api_key,
        timeout=config.ragas_timeout_seconds,
    )
    embedding = OpenAIEmbeddings(
        model=config.ragas_embedding_model,
        openai_api_base=config.ragas_embedding_base_url,
        openai_api_key=config.ragas_embedding_api_key,
        timeout=config.ragas_timeout_seconds,
    )
    return LangchainLLMWrapper(judge), LangchainEmbeddingsWrapper(embedding)


def _new_ragas_metric_objects(config: WorkerConfig, include_context_metrics: bool) -> list[Any]:
    requested = set(config.ragas_metrics)
    metrics: list[Any] = []

    try:
        from ragas.metrics import FactualCorrectness, Faithfulness, LLMContextRecall, SemanticSimilarity

        if include_context_metrics and "faithfulness" in requested:
            metrics.append(Faithfulness())
        if "answer_correctness" in requested:
            metrics.extend([FactualCorrectness(), SemanticSimilarity()])
        if include_context_metrics and "context_recall" in requested:
            metrics.append(LLMContextRecall())
        return metrics
    except Exception:
        from ragas.metrics import answer_correctness, answer_similarity, context_recall, faithfulness

        if include_context_metrics and "faithfulness" in requested:
            metrics.append(faithfulness)
        if "answer_correctness" in requested:
            metrics.extend([answer_correctness, answer_similarity])
        if include_context_metrics and "context_recall" in requested:
            metrics.append(context_recall)
        return metrics


def _normalize_scores(raw: dict[str, Any], include_context_metrics: bool) -> dict[str, Any]:
    result: dict[str, Any] = {"ragas_error": 0.0}

    faithfulness = _first_score(raw, "faithfulness")
    context_recall = _first_score(raw, "llm_context_recall", "context_recall", "ragas_context_recall")
    factual = _first_score(raw, "factual_correctness", "factuality")
    similarity = _first_score(raw, "semantic_similarity", "answer_similarity")
    direct_answer_correctness = _first_score(raw, "answer_correctness")

    if include_context_metrics:
        if faithfulness is not None:
            result["faithfulness"] = faithfulness
        if context_recall is not None:
            result["ragas_context_recall"] = context_recall
    if factual is not None:
        result["factual_correctness"] = factual
    if similarity is not None:
        result["answer_similarity"] = similarity
    if factual is not None and similarity is not None:
        result["answer_correctness"] = 0.75 * factual + 0.25 * similarity
    elif direct_answer_correctness is not None:
        result["answer_correctness"] = direct_answer_correctness

    return result


def _context_texts(evaluation: dict[str, Any]) -> list[str]:
    contexts = evaluation.get("finalContexts") or evaluation.get("retrievedContexts") or []
    texts: list[str] = []
    seen: set[str] = set()
    for item in contexts:
        if isinstance(item, dict):
            text = item.get("text")
        else:
            text = item
        if text:
            value = str(text)
            if value not in seen:
                texts.append(value)
                seen.add(value)
    return texts


def _has_required_fields(case: dict[str, Any], evaluation: dict[str, Any]) -> bool:
    return bool(case.get("question") and evaluation.get("answer") and case.get("expectedAnswer"))


def _result_row(result: Any) -> dict[str, Any]:
    if hasattr(result, "scores") and result.scores:
        return dict(result.scores[0])
    if hasattr(result, "to_pandas"):
        records = result.to_pandas().to_dict(orient="records")
        return dict(records[0]) if records else {}
    if isinstance(result, dict):
        return result
    return {}


def _first_score(raw: dict[str, Any], *keys: str) -> float | None:
    for key in keys:
        if key not in raw:
            continue
        value = raw.get(key)
        try:
            score = float(value)
        except (TypeError, ValueError):
            continue
        if math.isfinite(score):
            return score
    return None


def _safe_error(exc: Exception) -> str:
    message = str(exc)
    message = re.sub(r"Bearer\s+\S+", "[redacted]", message)
    message = re.sub(r"sk-[A-Za-z0-9_-]+", "sk-[redacted]", message)
    return message[:500]
