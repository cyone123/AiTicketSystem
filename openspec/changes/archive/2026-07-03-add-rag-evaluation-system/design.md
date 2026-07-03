## Context

AiTicketSystem already has a production RAG path for local knowledge-base chat: document preprocessing writes chunks to PgVector and Elasticsearch, the knowledge-base query router selects vector and BM25 retrievers, RRF fuses candidates, optional reranking filters final context, and `MainAiServiceImpl` streams model output with retry, circuit breaker, fallback, token accounting, and feedback persistence.

The missing piece is an evaluation loop. Today, a change to chunking, prompt text, retrieval thresholds, reranker settings, embedding model, or chat model can improve some answers while silently regressing others. Existing user feedback and token logs help online monitoring, but they do not explain whether failure came from routing, retrieval, context injection, generation, or ticket escalation.

This design adds a RAG evaluation system around the current Java backend rather than replacing the RAG pipeline. The system combines curated offline datasets, RAGAS-based Python sidecar evaluation, persisted RAG traces, and admin visualizations.

## Goals / Non-Goals

**Goals:**

- Store curated evaluation datasets with golden questions, expected answers, expected evidence, expected route behavior, category, and difficulty.
- Run repeatable offline evaluation jobs against the existing backend RAG pipeline.
- Use a Python sidecar worker for RAGAS-style metrics while keeping the Spring Boot backend as the source of truth for datasets, runs, results, and dashboard APIs.
- Persist online RAG traces that separate route decisions, retriever results, fused/reranked final chunks, model behavior, latency, token usage, and user feedback.
- Provide admin dashboard views for dataset management, evaluation execution, metric trends, and regression comparison.
- Support regression gates for retrieval and answer quality before enabling RAG-related changes.

**Non-Goals:**

- Replace LangChain4j, PgVector, Elasticsearch, or the existing chat streaming contract.
- Make the Python worker part of the synchronous chat path.
- Require a paid external evaluation platform.
- Auto-train or fine-tune models based on evaluation results.
- Fully automate human judgment; manual review remains part of the workflow for ambiguous cases.

## Decisions

### Store evaluation state in the backend database

The backend will own evaluation datasets, dataset cases, runs, per-case results, aggregate metrics, and online traces. This follows the existing service/mapper/entity pattern and lets the admin dashboard query one API.

Alternatives considered:
- Store eval cases in YAML/CSV only. This is simple for CI but poor for admin editing, filtering, feedback promotion, and history.
- Let the Python worker own its database. This splits ownership and makes the dashboard depend on a second persistence model.

### Use a Python RAGAS sidecar worker

The worker will execute offline evaluation jobs outside the chat request path. It will fetch run configuration and cases from backend APIs or the database, call a backend evaluation endpoint that returns both answer and trace, compute metrics with RAGAS-style evaluators, and write results back.

The first supported metrics should include:
- retrieval: hit@k, recall@k, MRR, nDCG, context precision, context recall
- generation: answer correctness, answer relevance, faithfulness/groundedness
- behavior: route accuracy, no-answer accuracy, ticket escalation accuracy
- operations: latency, token usage, fallback count, retrieval degradation count

Alternatives considered:
- Implement all metrics in Java. This avoids a sidecar but duplicates a mature Python evaluation ecosystem.
- Use LangSmith/hosted tracing as the primary system. This is powerful but adds platform coupling and may expose sensitive enterprise chat data externally.

### Add an internal evaluation endpoint instead of reusing only `/chat`

The worker needs deterministic structured output: answer text, trace id, retrieved chunks, final injected chunks, route decision, model id, token usage, latency, and failure details. A new admin/internal endpoint will run the same RAG path but return a non-streaming structured response for evaluation.

The public streaming `/chat` contract remains unchanged. Shared orchestration code should be extracted carefully so production chat and evaluation calls use the same retrieval and prompt behavior.

Alternatives considered:
- Consume streaming `/chat` in the worker. This tests the public contract but makes trace capture and metric attribution fragile.
- Call retrievers directly from Python. This bypasses Java routing, fallback, and LangChain4j behavior, so it does not evaluate the real system.

### Persist online RAG traces with retention

Production requests will asynchronously persist a compact trace. The trace must include identifiers and rankings, not full secrets or excessive prompt bodies. Full retrieved document text should be omitted by default or truncated behind an admin-only debug flag.

Trace retention should be configurable. Evaluation runs are durable; online traces can be sampled and expired.

Alternatives considered:
- Rely only on logs. Logs are harder to query, compare, and link to feedback.
- Store full prompts and context. This helps debugging but raises privacy and storage risk.

### Treat user feedback as weak labels

`HELPFUL` and `NOT_HELPFUL` feedback will not replace golden labels. Instead, negative feedback and ticket escalation flows should become candidates for dataset review. Admins can promote a trace into an evaluation case after adding expected answer/evidence.

Alternatives considered:
- Automatically convert all negative feedback into failed eval cases. This creates noisy labels because dissatisfaction can come from UX, missing documents, or user expectations.

### Compare runs by configuration snapshot

Every evaluation run will store the model id, prompt id or prompt version, retrieval parameters, reranker state, embedding configuration summary, dataset version, and worker/evaluator version. Comparisons must use these snapshots rather than current mutable config.

Alternatives considered:
- Compare only by run timestamp. This makes regressions hard to explain.

## Data Model Sketch

- `rag_eval_dataset`: dataset metadata, owner, status, version, description.
- `rag_eval_case`: question, expected answer, expected route, expected source documents, expected chunk ids, category, difficulty, tags, enabled flag.
- `rag_eval_run`: dataset id/version, run name, model id, prompt snapshot, retrieval config snapshot, worker version, status, aggregate metrics, timestamps.
- `rag_eval_case_result`: run id, case id, answer, trace id, metric JSON, pass/fail flags, latency, token usage, error details, review status.
- `rag_trace`: request id, user/session/message ids where available, route decision, query transform summary, vector/BM25 hits, fused/final chunk ids, rerank scores where available, model id, fallback model id, latency, token usage, feedback, created time.

JSON columns are acceptable for metric maps and configuration snapshots if the project database supports them; otherwise store them as text with validated JSON serialization.

## Execution Flow

Offline run:

1. Admin creates or selects a dataset and starts an evaluation run.
2. Backend creates `rag_eval_run` with status `PENDING` and immutable config snapshot.
3. Python worker claims pending runs.
4. Worker iterates enabled cases and calls the backend internal evaluation endpoint.
5. Backend runs the same RAG pipeline and returns structured answer plus trace.
6. Worker computes RAGAS-style and deterministic retrieval metrics.
7. Worker writes `rag_eval_case_result` records and final aggregate metrics.
8. Admin dashboard shows score trends, failures, and run-to-run deltas.

Online monitoring:

1. Production chat executes normally.
2. Backend asynchronously records compact RAG trace data.
3. User feedback and ticket escalation can be linked to the trace.
4. Admins filter poor traces and promote selected examples into eval cases.

## Risks / Trade-offs

- RAGAS judge models may be inconsistent for Chinese enterprise Q&A → Use deterministic retrieval metrics first, calibrate judge prompts on a manually reviewed sample, and show confidence/manual-review state.
- Python worker adds deployment complexity → Keep it sidecar-only, idempotent, and safe to stop/retry.
- Evaluation calls can consume tokens and reranker quota → Add run-level limits, concurrency settings, and cost estimates before execution.
- Trace persistence can expose sensitive content → Store compact identifiers by default, truncate optional text, restrict admin APIs, and apply retention.
- Evaluation endpoint may drift from production chat → Share core orchestration code and include tests that verify both paths use the same retrieval/prompt components.
- Golden datasets can become stale as documents change → Version datasets and record expected chunk ids plus source document identifiers; mark cases needing review when source documents are deleted or re-ingested.

## Migration Plan

1. Add database tables and backend entities/mappers/services for datasets, cases, runs, results, and traces.
2. Add trace capture to the RAG pipeline behind configuration with conservative sampling.
3. Add internal evaluation API and reuse the production RAG orchestration.
4. Add Python worker scaffold with configuration, run claiming, backend client, RAGAS metric execution, and result publishing.
5. Add admin UI for datasets, runs, result detail, and comparison charts.
6. Seed an initial dataset from known handbook questions and selected real feedback conversations.
7. Enable manual run execution in development/staging.
8. Add optional CI/manual regression command after metrics stabilize.

Rollback:
- Disable trace capture and worker scheduling by configuration.
- Keep new evaluation tables unused; production chat remains unchanged.
- Remove dashboard navigation entries if evaluation is disabled.

## Open Questions

- Which judge model should the worker use for RAGAS metrics in the default local environment?
- Should the worker call backend APIs only, or is direct database access acceptable for faster batch reads/writes?
- What is the initial pass threshold for launch: retrieval-first only, or combined retrieval plus generation quality?
- How much online trace sampling is acceptable in production?
