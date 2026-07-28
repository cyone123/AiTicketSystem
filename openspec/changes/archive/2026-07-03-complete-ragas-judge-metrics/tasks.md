## 1. OpenSpec

- [x] 1.1 Create `complete-ragas-judge-metrics` proposal, design, specs, and task list

## 2. Backend Structured Contexts

- [x] 2.1 Add `RagEvalContextVO` and extend `RagEvalStructuredResponseVO` with `retrievedContexts` and `finalContexts`
- [x] 2.2 Capture retrieved/final context text in `RagTraceCollector` for evaluation responses while keeping persisted traces compact
- [x] 2.3 Include context payloads in `MainAiServiceImpl.evaluateStructured()` responses
- [x] 2.4 Add or update backend tests covering context response shape and compact trace persistence

## 3. Python Worker RAGAS Metrics

- [x] 3.1 Add judge/embedding env config, redacted snapshot helpers, and config validation
- [x] 3.2 Replace `ragas_available` placeholder with a RAGAS adapter that computes faithfulness, factual correctness, answer similarity, answer correctness, and RAGAS context recall
- [x] 3.3 Make worker pass/fail gating route-aware and aggregate only metrics present on each case
- [x] 3.4 Publish redacted evaluator snapshots when completing runs and isolate per-case RAGAS failures
- [x] 3.5 Add Python tests for config validation, RAGAS success, no-answer skipping, aggregation, and per-case judge failure

## 4. Dashboard, Samples, and Docs

- [x] 4.1 Show RAGAS metric columns and judge error status in the admin RAG evaluation result table/detail area
- [x] 4.2 Add uploadable student-handbook evaluation sample content and expand seed cases
- [x] 4.3 Document judge env vars, run flow, metric semantics, and troubleshooting

## 5. Verification

- [x] 5.1 Run Python worker tests
- [x] 5.2 Run backend tests when Maven is available, otherwise document the environment limitation
- [x] 5.3 Run frontend build if dashboard files changed
