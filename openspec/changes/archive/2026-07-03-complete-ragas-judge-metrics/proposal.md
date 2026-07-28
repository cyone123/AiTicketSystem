## Why

The current RAG evaluation worker only records whether RAGAS is importable, so judge-based metrics such as faithfulness and answer correctness are not actually executed. This leaves the admin dashboard unable to distinguish grounded answers from plausible hallucinations.

This change completes the RAGAS integration by wiring explicit judge and embedding model configuration, returning evaluation-only context text to the worker, and publishing real RAGAS metric values alongside deterministic retrieval metrics.

## What Changes

- Add evaluation-only context payloads to the structured RAG evaluation response so the worker can judge answer grounding against retrieved evidence text.
- Add Python worker configuration for OpenAI-compatible judge and embedding models, defaulting to DashScope-compatible model names without storing secrets in source files.
- Replace the RAGAS availability placeholder with real metric execution for faithfulness, answer correctness, factual correctness, answer similarity, and RAGAS context recall.
- Make metric aggregation and pass/fail gating aware of case route type and missing metrics.
- Extend admin result display, documentation, and seed samples so RAGAS runs are understandable and repeatable.

## Capabilities

### New Capabilities
- `ragas-judge-metrics`: Runs configured RAGAS judge metrics for offline RAG evaluation and records real per-case and aggregate scores.

### Modified Capabilities
- `rag-evaluation-system`: Structured evaluation responses include evaluation-only context text, and evaluation runs surface judge configuration snapshots and RAGAS metric failures.

## Impact

- Backend: structured evaluation response VOs and trace collection for evaluation-only context text.
- Python worker: config, RAGAS adapter, metric aggregation, threshold gating, and tests.
- Frontend: admin RAG evaluation result columns and failure details.
- Documentation and sample data: worker judge env vars, sample handbook content, and expanded seed cases.
- Dependencies: Python worker requires RAGAS plus OpenAI-compatible LangChain wrappers for judge and embedding models.
