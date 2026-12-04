# RAG Evaluation System

This document describes how to deploy, operate, and roll back the AiTicketSystem RAG evaluation system.

## Database Initialization

Initialize a new application database with [init.sql](../backend/src/main/resources/sql/init.sql). It includes the RAG evaluation tables, online traces and multi-knowledge-base routing fields. To load the sample dataset, import [rag-evaluation-seed.sql](../backend/src/main/resources/sql/rag-evaluation-seed.sql) afterward.

The seed dataset is intentionally marked with some `REVIEW_NEEDED` cases because source document ids and chunk ids must be calibrated after the local knowledge base is ingested.

## Backend Configuration

Configuration lives under `rag.evaluation`:

- `enabled`: master switch for evaluation features.
- `trace.enabled`: enables online trace capture.
- `trace.sample-rate`: fraction of online chat requests to persist.
- `trace.retention-days`: online trace retention window. Evaluation-linked traces are preserved.
- `worker.token`: shared token for the Python sidecar worker. Set `RAG_EVAL_WORKER_TOKEN` outside source control.
- `thresholds.*`: default regression gate thresholds.

Do not store real API keys, database passwords, or judge-model credentials in source files.

## Worker Setup

```bash
python -m venv .venv
.venv\Scripts\activate
pip install -r rag_eval_worker/requirements.txt
set RAG_EVAL_BACKEND_URL=http://localhost:8080
set RAG_EVAL_WORKER_TOKEN=<same token as backend>
python -m rag_eval_worker.worker --once
```

The worker claims one pending run, loads enabled cases, calls the backend structured evaluation endpoint, computes deterministic retrieval metrics, runs configured RAGAS judge metrics, publishes per-case results, and completes or fails the run.

## Judge Model and RAGAS

RAGAS runs inside the Python worker, not in the browser and not in the online chat request path. The backend returns evaluation-only context text to the trusted worker; persisted traces still keep only compact chunk identifiers.

Enable RAGAS and configure OpenAI-compatible judge/embedding models with environment variables:

```powershell
$env:RAG_EVAL_ENABLE_RAGAS="true"
$env:RAGAS_REQUIRED="true"
$env:RAGAS_JUDGE_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:RAGAS_JUDGE_API_KEY="<your-key>"
$env:RAGAS_JUDGE_MODEL="qwen-plus"
$env:RAGAS_EMBEDDING_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:RAGAS_EMBEDDING_API_KEY="<your-key>"
$env:RAGAS_EMBEDDING_MODEL="text-embedding-v4"
$env:RAGAS_METRICS="faithfulness,answer_correctness,context_recall"
```

The worker publishes:

- `faithfulness`
- `ragas_context_recall`
- `factual_correctness`
- `answer_similarity`
- `answer_correctness`

When a single case judge call fails, the case keeps its rule-based metrics, `passFlag` is forced to `false`, and the failure reason is appended to the result's `errorMessage` with the `RAGAS_ERROR: ` prefix (no fake judge scores are published).

Ground-truth handling: if a case has no `expectedChunkIds`, the retrieval metrics (`hit_at_k`, `recall_at_k`, `mrr`, `ndcg`, `context_precision`, `context_recall`) are omitted and the case metrics carry `retrieval_ground_truth_missing: true`; likewise a missing `expectedRoute` omits `route_accuracy` and sets `route_ground_truth_missing: true`. Missing ground truth never counts as a perfect score, and the run aggregate reports `*_ground_truth_missing_count` so incomplete datasets are visible.

`answer_correctness` is calculated as `0.75 * factual_correctness + 0.25 * answer_similarity` when those component metrics are available. `NO_ANSWER` cases skip context judge metrics and only judge whether the answer correctly refuses or explains missing knowledge.

Do not store real API keys, database passwords, or judge-model credentials in source files.

## Admin Workflow

1. Open `RAG评估` in the admin dashboard.
2. Create or select a dataset.
3. Add golden cases with expected route, expected answer, and expected evidence. The case editor lists knowledge-base documents (`GET /rag-evaluation/documents`) and, per selected document, its ready-version chunks with text previews (`GET /rag-evaluation/documents/{id}/chunks`) so `expectedSourceDocIds` / `expectedChunkIds` are picked instead of typed.
4. Create an evaluation run with model id and config snapshots.
5. Start the Python worker. The worker automatically claims pending runs and computes RAGAS metrics.
6. Inspect aggregate metrics and failed cases.
7. Promote poor online traces or ticket-escalation conversations into draft cases.
8. Complete draft cases by adding expected answer and evidence before enabling them.

## Regression Reports

Use the worker report helper to create a machine-readable comparison:

```bash
python -m rag_eval_worker.report ^
  --baseline baseline-run.json ^
  --candidate candidate-run.json ^
  --thresholds thresholds.json ^
  --output rag-regression-report.json
```

The backend comparison API also returns JSON suitable for dashboards:

```text
GET /api/rag-evaluation/runs/compare?baselineRunId=1&candidateRunId=2
```

## Privacy and Trace Safety

RAG traces are compact by default:

- stored: route, chunk identifiers, rankings, model id, latency, token usage, feedback linkage
- truncated: question, answer preview, transformed query
- omitted: API keys, credentials, full prompt payloads, full retrieved document bodies

Only admins can view trace data. Worker APIs require `X-RAG-EVAL-WORKER-TOKEN`.

## Staging Rollout

1. Check that the initialized application database includes the evaluation tables.
2. Enable trace sampling at a low rate in staging.
3. Seed the initial dataset and calibrate expected chunk ids.
4. Run several baseline evaluations.
5. Tune thresholds based on deterministic metrics first.
6. Enable RAGAS metrics after judge model behavior is reviewed on the sample dataset.
7. Add the regression report to release checks.

Suggested initial thresholds:

- hit@k: 0.8
- context recall: 0.7
- route accuracy: 0.9
- max average latency: 30000 ms

## Rollback

1. Set `rag.evaluation.trace.enabled=false`.
2. Stop the Python worker.
3. Hide or ignore the dashboard navigation entry if needed.
4. Leave evaluation tables in place; production chat does not depend on worker execution.
5. Restore trace sampling later by re-enabling configuration.
