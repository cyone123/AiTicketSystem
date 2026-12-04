## ADDED Requirements

### Requirement: Deterministic ingestion performance corpora
The benchmark suite SHALL generate versioned ingestion corpora from declared seeds and SHALL record enough metadata to prove that every experiment group used identical source inputs.

#### Scenario: Generate a corpus from a fixed seed
- **WHEN** an operator generates the same named corpus with the same generator version, seed, and size parameters
- **THEN** the suite produces the same file set and SHA-256 checksum manifest

#### Scenario: Prevent document-local deduplication from collapsing workload
- **WHEN** the generator creates repeated structural sections for a performance document
- **THEN** each generated section contains deterministic unique content so the preprocessing deduplicator preserves the intended workload scale

#### Scenario: Freeze observed chunk counts
- **WHEN** a calibration ingestion completes for a generated corpus
- **THEN** the suite records the observed post-preprocessing chunk count per document and total corpus count for use by later correctness gates

### Requirement: Declarative and validated experiment matrix
The benchmark suite SHALL load experiment groups from a versioned declarative matrix and MUST reject ambiguous, obsolete, or invalid parameter combinations before starting a backend process or mutating benchmark data.

#### Scenario: Load a valid contribution group
- **WHEN** the matrix declares a unique group with corpus, model mode, W/C/Q/F/EB/VB/P, Elasticsearch state, warm-up count, and measured round count
- **THEN** the suite resolves a complete effective configuration and records it in the run manifest

#### Scenario: Reject an obsolete parameter
- **WHEN** a matrix uses `rag.ingestion.document-concurrency`
- **THEN** validation fails with an explanation that `worker-count` is the authoritative document concurrency setting

#### Scenario: Reject invalid batch or concurrency values
- **WHEN** any required concurrency, queue, pool, or batch value is missing, non-integral, or outside the accepted range
- **THEN** the suite fails before backend startup and reports the exact group and field

#### Scenario: Keep experiment roles honest
- **WHEN** a Mock group is labeled as real-provider confirmation or a real-provider group omits provider/model metadata
- **THEN** matrix validation rejects the group

### Requirement: Restart-aware ingestion experiment orchestration
The benchmark suite SHALL execute warm-up and measured rounds through the existing batch ingestion contract and SHALL restart the benchmark backend whenever startup-bound executor, connection-pool, model-mode, or storage settings change between groups.

#### Scenario: Run a measured round
- **WHEN** the backend is healthy and the runner submits the declared source-document IDs to `/document/ingest/batch`
- **THEN** the runner persists the batch response immediately, polls every submitted job to a terminal state, and exports the final job records

#### Scenario: Change executor-backed parameters
- **WHEN** consecutive groups use different W, C, Q, or P values
- **THEN** the lifecycle wrapper starts a new benchmark backend process with the new environment before executing the next group

#### Scenario: Protect unrelated Java processes
- **WHEN** the lifecycle wrapper stops a group backend
- **THEN** it terminates only the process that it started and MUST NOT kill processes discovered solely by executable name or port

#### Scenario: Separate warm-up from measured evidence
- **WHEN** a group declares one or more warm-up rounds
- **THEN** the suite stores their artifacts as non-measured and excludes them from statistical aggregates

#### Scenario: Resume an interrupted suite
- **WHEN** the suite is restarted with completed valid round artifacts already present
- **THEN** it can skip those rounds or explicitly rerun them without silently merging duplicate evidence

### Requirement: Correlated ingestion metric artifacts
The benchmark suite SHALL correlate batch summaries, per-document ingestion logs, durable job records, resource samples, and storage validation by stable batch, job, document, and ingest-version identifiers.

#### Scenario: Parse per-document ingestion metrics
- **WHEN** a backend log contains a `文档入库指标` record for a known job ID
- **THEN** the aggregator emits its phase durations, batch counts, chunk count, success flag, document ID, and ingest version in machine-readable form

#### Scenario: Parse a batch wall-clock summary
- **WHEN** a backend log contains a `文档批量索引指标` record for the submitted batch ID
- **THEN** the aggregator emits requested/submitted/success/failed/unresolved counts, total wall-clock duration, document duration summary, queue wait, and attempt count

#### Scenario: Ignore unrelated interleaved logs
- **WHEN** the backend log contains ingestion records for jobs outside the run's persisted batch mapping
- **THEN** the aggregator excludes those records from the run summary

#### Scenario: Preserve wall-clock semantics
- **WHEN** embedding batches execute concurrently
- **THEN** the suite uses batch submission-to-terminal duration for throughput and treats cumulative `embeddingDurationMs` only as auxiliary work time

#### Scenario: Cross-check independent timings
- **WHEN** runner timestamps, durable job timestamps, and the backend batch summary disagree beyond a declared tolerance
- **THEN** the round is marked invalid and the discrepancy is retained in its artifacts

### Requirement: Correctness-gated performance inclusion
The benchmark suite MUST validate ingestion correctness for every measured round and MUST exclude any failed round from performance aggregates while preserving its raw evidence.

#### Scenario: Accept a correct vector-only round
- **WHEN** all submitted jobs succeed once, every source document publishes the expected ready version, PgVector current-version row counts equal frozen chunk counts, and chunk identities are unique
- **THEN** the round passes the correctness gate and is eligible for aggregation

#### Scenario: Reject unexpected retries or incomplete jobs
- **WHEN** a non-fault experiment has failed/unresolved jobs or total attempts differ from submitted job count
- **THEN** the round fails the correctness gate

#### Scenario: Reject version or row-count mismatch
- **WHEN** a source ready version, PgVector ingest version, expected chunk count, or chunk identity invariant does not match
- **THEN** the round fails the correctness gate and reports the affected document and invariant

#### Scenario: Validate Elasticsearch parity
- **WHEN** Elasticsearch is enabled for a measured round
- **THEN** the gate also requires the benchmark index current-version chunk count to match the corresponding PgVector count for every document

#### Scenario: Preserve invalid evidence
- **WHEN** any correctness check fails
- **THEN** raw logs, responses, exports, resource samples, and the failed `correctness.json` remain available but the round contributes no performance figure

### Requirement: Benchmark-only cleanup fails closed
The benchmark suite SHALL provide cleanup for isolated run resources and MUST refuse any target that is unresolved, broad, outside the workspace result area, or not explicitly identifiable as a benchmark resource.

#### Scenario: Clean an explicitly isolated run
- **WHEN** the active profile is benchmark, all database/table/index names contain the configured benchmark marker, and the operator supplies the acknowledgment flag
- **THEN** the cleanup command resolves and displays exact targets before deleting only the run's known benchmark data

#### Scenario: Reject a production-like vector table
- **WHEN** cleanup resolves the PgVector table to `handbook` or to a name without the required benchmark marker
- **THEN** cleanup refuses to execute

#### Scenario: Reject a production-like Elasticsearch index
- **WHEN** cleanup resolves the Elasticsearch index to `smartticket-rag-chunks` or to a name without the required benchmark marker
- **THEN** cleanup refuses to execute

#### Scenario: Protect filesystem scope
- **WHEN** a requested result path resolves outside `benchmark/results` or to the repository/workspace root
- **THEN** cleanup refuses recursive deletion

#### Scenario: Redact secrets
- **WHEN** cleanup, validation, or orchestration writes manifests, errors, or command summaries
- **THEN** database passwords, API keys, tokens, and authorization headers are recursively redacted

### Requirement: Statistically valid and traceable reporting
The benchmark suite SHALL derive reports only from validated artifacts and SHALL state sample sizes, configuration, model mode, corpus identity, variability, and limitations alongside every comparison.

#### Scenario: Aggregate a stable five-round group
- **WHEN** five valid measured rounds exist for a group and throughput variability is within the declared threshold
- **THEN** the report publishes median batch duration and throughput, range/CV, per-document P50/P95, resource summaries, and source artifact paths

#### Scenario: Avoid unsupported batch percentiles
- **WHEN** only five batch-level samples exist
- **THEN** the report MUST NOT publish a batch P95 and instead reports median, range, and coefficient of variation

#### Scenario: Mark a noisy group
- **WHEN** valid measured-round throughput has a coefficient of variation above 5 percent
- **THEN** the report marks the group unstable, recommends expansion to ten rounds, and withholds its resume candidate figure

#### Scenario: Report sequential marginal contribution
- **WHEN** A0 through A4 are compared
- **THEN** the report labels adjacent deltas as sequential marginal contributions and labels A0-to-A4 as the combined improvement

#### Scenario: Distinguish Mock and real-provider evidence
- **WHEN** a report includes Mock embedding results
- **THEN** it visibly labels them as controlled Mock evidence and MUST NOT describe Mock absolute throughput as third-party model capacity

#### Scenario: Emit an eligible resume candidate
- **WHEN** a comparison has sufficient valid rounds, stable variability, complete manifests, and passing correctness gates
- **THEN** the renderer may emit a candidate statement containing corpus size, model mode, compared parameters, wall-clock change, throughput change, success rate, and peak RSS

#### Scenario: Withhold a resume candidate
- **WHEN** evidence is incomplete, correctness failed, sample size is insufficient, or model mode is ambiguous
- **THEN** the report emits the reason and no resume-ready numeric claim

### Requirement: Benchmark tooling is automatically verified
The ingestion benchmark suite SHALL include automated tests for deterministic generation, matrix validation, parsing, statistics, correctness gates, secret redaction, cleanup refusal, and interruption/resume behavior.

#### Scenario: Run benchmark unit tests
- **WHEN** the benchmark test suite executes without external databases or model APIs
- **THEN** deterministic fixtures verify the runner's pure logic and all safety failures without mutating real resources

#### Scenario: Run isolated smoke ingestion
- **WHEN** an operator explicitly starts the benchmark profile with isolated services and a tiny corpus
- **THEN** the suite can complete one warm-up and one measured round, produce the required artifacts, pass correctness validation, and render a non-formal report
