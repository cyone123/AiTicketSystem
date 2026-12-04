# ragas-judge-metrics Specification

## Purpose
Define how the offline evaluation worker configures a judge, reports its metrics, and applies route-aware gates.

## Requirements
### Requirement: Configured RAGAS judge execution
The system SHALL allow the Python evaluation worker to run real RAGAS judge metrics using explicitly configured OpenAI-compatible judge and embedding models.

#### Scenario: Worker validates judge configuration
- **WHEN** RAGAS metrics are enabled and required
- **THEN** the worker validates judge base URL, judge API key, judge model, embedding base URL, embedding API key, and embedding model before executing cases
- **AND** any validation failure marks the run failed without exposing API key values

#### Scenario: Worker computes judge metrics
- **WHEN** a case has a question, generated answer, expected answer, and retrieved context text
- **THEN** the worker computes faithfulness, RAGAS context recall, factual correctness, answer similarity, and answer correctness
- **AND** it publishes those metric values in the case result metrics JSON

#### Scenario: No-answer case skips context judging
- **WHEN** a case expects `NO_ANSWER`
- **THEN** the worker skips faithfulness and RAGAS context recall
- **AND** it still judges whether the answer correctly refuses or explains the missing knowledge

#### Scenario: Per-case judge failure is isolated
- **WHEN** RAGAS fails for one case after configuration validation succeeds
- **THEN** the worker records `ragas_error=1` and a judge error summary for that case
- **AND** it continues evaluating remaining cases

### Requirement: Redacted evaluator snapshot
Evaluation runs SHALL store enough evaluator configuration to reproduce judge behavior without storing secrets.

#### Scenario: Run completes with judge snapshot
- **WHEN** a worker completes a run
- **THEN** the run records enabled RAGAS metrics, judge model, embedding model, base URL hosts, language, and worker version
- **AND** it does not store API keys or authorization headers

### Requirement: Route-aware judge gate
Regression gates SHALL evaluate RAGAS metrics according to the expected route of each case.

#### Scenario: Local knowledge-base case gate
- **WHEN** a `LOCAL_KB` case is evaluated
- **THEN** the pass flag requires retrieval metrics, faithfulness, answer correctness, and RAGAS context recall to meet configured thresholds

#### Scenario: Non-local case gate
- **WHEN** a `NO_ANSWER` or `TICKET_ESCALATION` case is evaluated
- **THEN** the pass flag requires route accuracy and answer correctness
- **AND** absent context judge metrics do not count as zero in aggregate metrics

