# RAG Evaluation Worker

Python sidecar worker for AiTicketSystem RAG evaluation runs.

## Local Setup

```powershell
cd rag_eval_worker
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -c "import ragas; print(ragas.__version__)"
```

## Configuration

Environment variables:

- `RAG_EVAL_BACKEND_URL`: backend base URL, default `http://localhost:8080`
- `RAG_EVAL_WORKER_TOKEN`: worker token, must match `rag.evaluation.worker.token`
- `RAG_EVAL_WORKER_ID`: worker instance id, default `local-worker`
- `RAG_EVAL_WORKER_VERSION`: worker version string, default `local-dev`
- `RAG_EVAL_ENABLE_RAGAS`: defaults to `true`. Set it to `false` for a deterministic-only run.
- `RAGAS_JUDGE_BASE_URL`: OpenAI-compatible judge base URL
- `RAGAS_JUDGE_API_KEY`: judge API key
- `RAGAS_JUDGE_MODEL`: judge model, default `qwen-plus`
- `RAGAS_EMBEDDING_BASE_URL`: OpenAI-compatible embedding base URL
- `RAGAS_EMBEDDING_API_KEY`: embedding API key
- `RAGAS_EMBEDDING_MODEL`: embedding model, default `text-embedding-v4`
- `RAGAS_METRICS`: comma-separated metrics, default `faithfulness,answer_correctness,context_recall`
- `RAGAS_LANGUAGE`: judge language hint, default `zh`
- `RAGAS_TIMEOUT_SECONDS`: judge request timeout, default `120`
- `RAGAS_MAX_WORKERS`: concurrent RAGAS metric tasks within one case; default `1`. Keep this bounded (for example `2`) when the judge provider has enough quota.
- `RAGAS_RETRIES`: retries for a transient judge/embedding failure or partial RAGAS row; default `0`. This retries only RAGAS and does not regenerate the evaluated answer.
- `RAGAS_RETRY_DELAY_SECONDS`: linear delay between RAGAS retries; default `5`.
- `RAGAS_REQUIRED`: fail the whole run when RAGAS config is missing, default `true`
- `RAG_EVAL_CASE_CONCURRENCY`: maximum number of evaluation cases in flight; default `1`. Use a small value such as `4` only when the evaluated model/provider has sufficient quota. For formal retrieval-only sweeps, disable RAGAS separately with `RAG_EVAL_ENABLE_RAGAS=false`.
- `RAG_EVAL_CASE_RETRIES`: retries for a structured backend evaluation that returns an error message; default `0`.
- `RAG_EVAL_CASE_RETRY_DELAY_SECONDS`: linear delay between those retries; default `2`.

DashScope-compatible PowerShell example:

```powershell
$env:RAG_EVAL_ENABLE_RAGAS="true"
$env:RAGAS_JUDGE_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:RAGAS_JUDGE_API_KEY="<your-key>"
$env:RAGAS_JUDGE_MODEL="qwen-plus"
$env:RAGAS_EMBEDDING_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:RAGAS_EMBEDDING_API_KEY="<your-key>"
$env:RAGAS_EMBEDDING_MODEL="text-embedding-v4"
```

## Run Once

```powershell
.\.venv\Scripts\python.exe -m rag_eval_worker.worker --once
```

Omit `--once` to process pending runs until the queue is empty or a run fails.

The admin dashboard creates a pending evaluation run and freezes its system prompt. This worker claims that run and sends the claimed `runId` and `promptSnapshot` with every structured evaluation request. The backend verifies the snapshot against the persisted run before evaluating, so changing the active system prompt cannot affect an in-flight run. The worker then computes deterministic metrics and, when enabled, RAGAS judge metrics, publishes results, and completes the run. No extra manual Python scoring step is needed after the worker is running.

## Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -q
```
