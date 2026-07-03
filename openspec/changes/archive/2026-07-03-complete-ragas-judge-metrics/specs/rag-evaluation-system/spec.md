## MODIFIED Requirements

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

### Requirement: Admin evaluation dashboard
The system SHALL provide admin dashboard views for dataset management, evaluation run execution, metric trend visualization, run comparison, per-case failure inspection, and RAGAS judge metric inspection.

#### Scenario: Inspect judge metrics
- **WHEN** an admin views evaluation results
- **THEN** the dashboard displays faithfulness, answer correctness, RAGAS context recall, and judge error status when those metrics are present

#### Scenario: Inspect failed judge case
- **WHEN** an admin opens or reviews a failed case result
- **THEN** the dashboard exposes the judge metric values and error summary stored in the metrics JSON without exposing judge credentials
