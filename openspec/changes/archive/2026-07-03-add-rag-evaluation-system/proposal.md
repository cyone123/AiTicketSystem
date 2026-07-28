## Why

The current RAG system has hybrid retrieval, reranking, model fallback, token logging, and user feedback, but it does not yet provide a repeatable way to measure whether retrieval and answers improve or regress. A dedicated RAG evaluation system is needed so prompt, model, chunking, retrieval, and reranker changes can be compared before rollout and monitored after rollout.

## What Changes

- Add a managed RAG evaluation dataset for golden questions, expected answers, expected evidence chunks, route expectations, categories, and difficulty levels.
- Add a lightweight Python sidecar worker that runs RAGAS-style offline evaluations against the backend chat/RAG pipeline and writes structured scores back to the backend database.
- Add backend APIs and services for creating datasets, launching evaluation runs, storing per-case results, and comparing runs.
- Add RAG trace persistence for online requests, including route decisions, vector/BM25 hits, fused/reranked chunk IDs, latency, token usage, model fallback, and user feedback linkage.
- Add admin dashboard views for dataset management, evaluation run history, metric trends, per-case inspection, and regression comparison.
- Add optional CI/manual regression gates so retrieval or prompt changes can be checked against the same evaluation set.
- Keep the production chat API behavior unchanged.

## Capabilities

### New Capabilities
- `rag-evaluation-system`: Evaluate and monitor the local knowledge-base RAG pipeline through curated datasets, offline RAGAS worker runs, online traces, metric storage, and admin visualizations.

### Modified Capabilities

None.

## Impact

- Backend data model and migrations for evaluation datasets, evaluation runs, evaluation results, and RAG traces.
- Backend RAG orchestration around `MainAiServiceImpl`, retrieval augmentor composition, retrievers, aggregators, and async persistence.
- New backend controllers and services under the existing controller/service/mapper conventions.
- New Python worker directory or service for RAGAS-based evaluation execution.
- Frontend admin dashboard additions for evaluation management and visualization.
- Optional local/dev dependencies for Python, RAGAS, pandas, and HTTP/database clients.
- Operational storage growth from traces and evaluation results; retention settings will be required.
