## 1. Database and Backend Model

- [x] 1.1 Add SQL migration for `rag_eval_dataset`, `rag_eval_case`, `rag_eval_run`, `rag_eval_case_result`, and `rag_trace`
- [x] 1.2 Add backend entities, DTOs, VOs, mappers, and mapper XML files for evaluation datasets, cases, runs, results, and traces
- [x] 1.3 Add service interfaces and implementations for dataset CRUD, case CRUD, run lifecycle, result persistence, and trace lookup
- [x] 1.4 Add configuration properties for evaluation enablement, trace sampling, trace retention, worker credentials, evaluator defaults, and metric thresholds
- [x] 1.5 Add validation rules for required dataset fields, expected route values, expected evidence references, and immutable run snapshots

## 2. RAG Trace Capture

- [x] 2.1 Introduce a request-scoped RAG trace collector that can record route decisions, transformed query summary, retriever hits, fused hits, final injected chunks, rerank scores, model id, fallback model id, latency, token usage, and errors
- [x] 2.2 Extend vector and BM25 retrieval wrappers to publish hit identifiers and ranking metadata to the trace collector without logging full chunk text
- [x] 2.3 Extend RRF aggregation and reranker handling to publish fused candidate identifiers, final chunk identifiers, and rerank scores when available
- [x] 2.4 Persist sampled online traces asynchronously after chat completion and link trace records to user/session/message context where available
- [x] 2.5 Add retention cleanup for expired online traces while preserving evaluation-linked traces

## 3. Structured Evaluation API

- [x] 3.1 Refactor shared RAG orchestration so production chat and evaluation calls use the same retrieval, prompt injection, model resolution, resilience, and fallback behavior
- [x] 3.2 Add an admin/internal endpoint to evaluate a single case and return structured answer, trace id, retrieval details, final context identifiers, model metadata, token usage, latency, and errors
- [x] 3.3 Add admin APIs for dataset management, case management, run creation, run status, result query, run comparison, and trace detail
- [x] 3.4 Add trusted worker APIs for claiming pending runs, publishing case results, updating run aggregate metrics, marking runs complete, and marking runs failed
- [x] 3.5 Enforce admin authorization on evaluation management APIs and worker credential validation on worker APIs

## 4. Python RAGAS Sidecar Worker

- [x] 4.1 Create a Python worker module with dependency files, environment configuration, logging, and local run instructions
- [x] 4.2 Implement backend client functions for claiming runs, loading cases, calling the structured evaluation endpoint, publishing case results, and finalizing runs
- [x] 4.3 Implement deterministic retrieval metrics: hit@k, recall@k, MRR, nDCG, context precision, context recall, route accuracy, no-answer accuracy, and ticket escalation accuracy
- [x] 4.4 Integrate RAGAS-style generation metrics for answer correctness, answer relevance, and faithfulness/groundedness with configurable judge model settings
- [x] 4.5 Add idempotent retry handling so worker restarts do not create duplicate final case results
- [x] 4.6 Add aggregate metric calculation and threshold pass/fail evaluation for completed runs
- [x] 4.7 Add worker unit tests for metric calculation, result serialization, retry behavior, and backend client error handling

## 5. Admin Dashboard

- [x] 5.1 Add frontend API clients for datasets, cases, runs, results, comparisons, and trace details
- [x] 5.2 Add admin navigation entry and views for evaluation dataset list, dataset detail, and case editing
- [x] 5.3 Add run creation and run history UI with status, configuration snapshot, aggregate metrics, latency, and token usage
- [x] 5.4 Add run comparison UI that highlights metric deltas, improved cases, regressed cases, route changes, and severe failures
- [x] 5.5 Add case result detail UI showing question, expected answer, actual answer, expected evidence, retrieved evidence identifiers, final injected identifiers, metric details, and linked trace
- [x] 5.6 Add workflow to promote selected not-helpful feedback or ticket-escalation traces into draft dataset cases

## 6. Regression Gate and Dataset Seeding

- [x] 6.1 Seed an initial evaluation dataset from known handbook questions, no-answer questions, and selected real conversation failures
- [x] 6.2 Add a manual command or backend API flow to run a candidate evaluation against a baseline run
- [x] 6.3 Add configurable regression thresholds for retrieval, generation, route behavior, latency, token usage, and severe case failures
- [x] 6.4 Produce a machine-readable regression report that can be used by CI or release checks
- [x] 6.5 Document how admins review failed cases and update dataset expectations when source documents change

## 7. Verification and Safety

- [x] 7.1 Add backend unit tests for dataset validation, run claiming concurrency, immutable snapshots, trace persistence, and access control
- [x] 7.2 Add integration-style tests verifying production chat and structured evaluation use the same RAG components
- [x] 7.3 Add tests for trace redaction, secret omission, text truncation, and retention cleanup
- [x] 7.4 Add frontend tests or smoke checks for dataset management, run detail, comparison, and case inspection views
- [x] 7.5 Run `mvn test` from `backend/` and record any environment limitations
- [x] 7.6 Run Python worker tests and record dependency or API-key limitations
- [x] 7.7 Run `npm run build` and `npm run lint` from `frontend/` and record any environment limitations

## 8. Documentation and Rollout

- [x] 8.1 Document database migration, worker setup, worker configuration, judge model configuration, and local development flow
- [x] 8.2 Document trace sampling, retention, privacy constraints, and safe dashboard usage
- [x] 8.3 Document staging rollout steps, initial metric calibration, and recommended pass thresholds
- [x] 8.4 Document rollback steps for disabling trace capture, worker execution, and dashboard navigation without affecting production chat
