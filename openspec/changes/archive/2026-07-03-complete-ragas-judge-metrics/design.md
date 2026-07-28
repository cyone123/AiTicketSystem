## Overview

This change keeps the Spring Boot backend as the source of truth for datasets, runs, traces, and dashboard APIs, while the Python sidecar remains responsible for expensive/offline judge metrics. The frontend still only creates and monitors runs; real RAGAS scoring happens automatically inside the worker after it claims a pending run.

## Data Flow

1. Admin creates an evaluation run from the dashboard.
2. Python worker claims the run and validates RAGAS configuration when enabled.
3. Worker calls the backend structured evaluation endpoint for each case.
4. Backend executes the same local RAG pipeline as production chat and returns answer, trace identifiers, chunk identifiers, and evaluation-only context text.
5. Worker computes deterministic retrieval metrics and RAGAS judge metrics.
6. Worker publishes per-case metrics and completes the run with aggregate metrics, threshold result, and a redacted evaluator snapshot.

## Backend Context Payload

`RagEvalStructuredResponseVO` gains `retrievedContexts` and `finalContexts`, each containing ranked context items with `chunkId`, `text`, `sourceDocId`, `chunkIndex`, and `retriever`. `RagTraceCollector` may keep these in memory during a request, but persistence continues to store only compact identifiers. This preserves existing trace privacy while giving RAGAS enough evidence text to judge faithfulness and context recall.

## Worker RAGAS Adapter

The worker reads judge and embedding settings from environment variables. Secrets remain in process env only; result snapshots include model names and base URL hosts but never API keys. RAGAS runs through a thin adapter so upstream API differences are isolated from worker orchestration. The adapter builds a single-turn sample with question, answer, expected answer, and retrieved context texts.

The public metric names written to `rag_eval_case_result.metrics` are stable:

- `faithfulness`
- `ragas_context_recall`
- `factual_correctness`
- `answer_similarity`
- `answer_correctness`
- `ragas_error`

`answer_correctness` is calculated as `0.75 * factual_correctness + 0.25 * answer_similarity`. For `NO_ANSWER` cases, context metrics are skipped and only refusal/answer correctness is judged.

## Gating and Failure Handling

Configuration errors fail the whole run before cases execute when RAGAS is enabled and required. Per-case judge failures do not abort the run; they publish `ragas_error=1` and an error summary so other cases still complete. Aggregation averages only cases that actually produced each metric.

Pass/fail gating is route-aware:

- `LOCAL_KB`: retrieval hit, id-based context recall, faithfulness, answer correctness, RAGAS context recall.
- `NO_ANSWER`: route accuracy and answer correctness.
- `TICKET_ESCALATION`: route accuracy and answer correctness.

## Samples and Documentation

The seed dataset is expanded with stable student-handbook questions that can run even before chunk IDs are calibrated. A separate uploadable sample handbook document provides the knowledge-base facts needed to produce meaningful context. Docs include exact PowerShell environment variables for DashScope-compatible judge and embedding models.
