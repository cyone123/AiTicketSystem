# rag-evaluation-system Specification

## Purpose
Define the evaluation datasets, run lifecycle, traces, and regression reports used to assess RAG behavior.

## Requirements
### Requirement: Evaluation datasets
The system SHALL allow admins to manage RAG evaluation datasets containing golden questions, expected answers, expected route behavior, expected evidence references, category, difficulty, tags, enabled state, and version metadata.

#### Scenario: Create dataset case
- **WHEN** an admin creates a dataset case with a question, expected answer, expected route, and expected evidence references
- **THEN** the system persists the case and associates it with the selected dataset version

#### Scenario: Disable dataset case
- **WHEN** an admin disables a dataset case
- **THEN** future evaluation runs for that dataset exclude the disabled case

#### Scenario: Source document review needed
- **WHEN** an expected source document or chunk referenced by a dataset case is deleted or re-ingested
- **THEN** the system marks affected cases as needing review

### Requirement: Evaluation run lifecycle
The system SHALL support creating, claiming, executing, completing, failing, and retrying RAG evaluation runs with the dataset version and selected model ID recorded at creation and the system prompt frozen for execution. The backend SHALL capture the effective retrieval configuration, including reranker settings, at creation and refresh it at claim.

#### Scenario: Start evaluation run
- **WHEN** an admin starts an evaluation run for a dataset
- **THEN** the system creates a pending run with the frozen prompt and an initial retrieval configuration snapshot

#### Scenario: Worker claims pending run
- **WHEN** a Python worker claims a pending run
- **THEN** the system marks the run as running, records worker identity/version, and refreshes the retrieval snapshot from the effective configuration
- **AND** the frozen prompt stays the same and no other worker can claim the run concurrently

#### Scenario: Run completes
- **WHEN** all enabled cases in a run have results
- **THEN** the system stores aggregate metrics and marks the run as completed

#### Scenario: Run fails
- **WHEN** the worker cannot finish a run because of an unrecoverable error
- **THEN** the system records the error details and marks the run as failed

### Requirement: Internal structured evaluation endpoint
The system SHALL provide an admin/internal evaluation endpoint that executes the same local RAG retrieval, prompt injection, model selection, retry, circuit breaker, and fallback behavior as production chat while returning structured evaluation output, including evaluation-only retrieved and final context text for offline judge metrics.

#### Scenario: Evaluate one case
- **WHEN** the worker submits a dataset case to the internal evaluation endpoint
- **THEN** the response includes answer text, trace id, route decision, retrieved chunk ids, final injected chunk ids, retrieved context items, final context items, model id, fallback model id when used, token usage, latency, and error details when applicable

#### Scenario: Preserve public chat contract
- **WHEN** the internal evaluation endpoint returns context text to trusted worker/admin callers
- **THEN** the public streaming chat endpoint continues to return the existing stream format

#### Scenario: Context text is not persisted in compact traces
- **WHEN** an online or offline trace is persisted
- **THEN** stored trace fields continue to contain compact identifiers and summaries rather than full retrieved document bodies

### Requirement: Python RAGAS sidecar worker
The system SHALL include a Python sidecar worker that can claim pending evaluation runs, execute cases against the backend evaluation endpoint, compute deterministic retrieval metrics and RAGAS-style generation metrics, and publish per-case and aggregate results.

#### Scenario: Worker computes metrics
- **WHEN** the worker receives answer and trace data for a case
- **THEN** it computes retrieval metrics, generation quality metrics, route accuracy, latency, and token metrics according to the run configuration

#### Scenario: Worker publishes case result
- **WHEN** the worker finishes evaluating one case
- **THEN** it stores the answer, metric values, pass/fail flags, trace id, latency, token usage, and any evaluator error details

#### Scenario: Worker retry is idempotent
- **WHEN** a worker retries a case after a transient failure
- **THEN** the system avoids duplicate final results for the same run and case

### Requirement: RAG trace persistence
The system SHALL persist compact RAG traces for online chat and offline evaluation, including route decision, transformed query summary, per-retriever hit identifiers, fused candidate identifiers, final injected chunk identifiers, rerank scores when available, model id, fallback model id, latency, token usage, feedback linkage, and creation time.

#### Scenario: Online trace recorded
- **WHEN** a production chat request completes and trace sampling allows recording
- **THEN** the system asynchronously persists a compact RAG trace without changing the user-visible response

#### Scenario: Trace linked to feedback
- **WHEN** a user submits helpful or not-helpful feedback for an AI answer
- **THEN** the system can associate that feedback with the corresponding trace when the trace exists

#### Scenario: Trace retention
- **WHEN** traces exceed the configured retention period
- **THEN** the system can delete expired online traces without deleting durable evaluation results

### Requirement: Admin evaluation dashboard
The system SHALL provide admin dashboard views for dataset management, evaluation run execution, metric trend visualization, run comparison, per-case failure inspection, and RAGAS judge metric inspection.

#### Scenario: Inspect judge metrics
- **WHEN** an admin views evaluation results
- **THEN** the dashboard displays faithfulness, answer correctness, RAGAS context recall, and judge error status when those metrics are present

#### Scenario: Inspect failed judge case
- **WHEN** an admin opens or reviews a failed case result
- **THEN** the dashboard exposes the judge metric values and error summary stored in the metrics JSON without exposing judge credentials

### Requirement: Feedback-to-dataset review workflow
The system SHALL allow admins to promote selected online traces, especially not-helpful feedback and ticket-escalation conversations, into draft evaluation dataset cases.

#### Scenario: Promote negative feedback trace
- **WHEN** an admin promotes a trace linked to not-helpful feedback
- **THEN** the system creates a draft dataset case populated with the user question, actual answer, trace evidence identifiers, and review-needed status

#### Scenario: Complete promoted case
- **WHEN** an admin adds expected answer, expected route, and expected evidence to a draft case
- **THEN** the system can enable that case for future evaluation runs

### Requirement: Regression gate reporting
The system SHALL provide a repeatable evaluation command or API flow that can be used manually or in CI to compare a candidate RAG configuration against a baseline run.

#### Scenario: Candidate passes gate
- **WHEN** a candidate run meets configured thresholds for retrieval, generation, route accuracy, and operational metrics
- **THEN** the gate reports success and records the compared baseline

#### Scenario: Candidate fails gate
- **WHEN** a candidate run falls below configured thresholds or has severe case regressions
- **THEN** the gate reports failure with the failing metrics and case identifiers

### Requirement: Evaluation safety and access control
The system MUST restrict evaluation dataset, run, result, trace, and worker-control APIs to admins or trusted worker credentials, and it MUST avoid exposing secrets, full API keys, database passwords, or unrestricted prompt/context payloads in persisted traces and dashboard responses.

#### Scenario: Non-admin access denied
- **WHEN** a non-admin user requests evaluation management APIs
- **THEN** the system denies the request

#### Scenario: Worker credential required
- **WHEN** the Python worker calls run-claim or result-publish APIs
- **THEN** the system accepts the request only if the worker credential is valid

#### Scenario: Sensitive content protected
- **WHEN** traces and evaluation results are persisted or returned to the dashboard
- **THEN** the system omits secrets and limits raw prompt/context text according to configured safety rules

