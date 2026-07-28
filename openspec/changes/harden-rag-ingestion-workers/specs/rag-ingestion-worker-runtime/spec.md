## ADDED Requirements

### Requirement: Fixed ingestion worker concurrency
The system SHALL run exactly the configured number of document ingestion worker loops after application startup, and each worker SHALL process at most one claimed document at a time.

#### Scenario: Startup creates fixed workers
- **WHEN** the application becomes ready with worker count set to four
- **THEN** the ingestion runtime starts four worker loops and does not enqueue additional worker loops for each submitted document

#### Scenario: Durable backlog is drained
- **WHEN** pending or expired jobs exist without a new HTTP submission
- **THEN** waiting workers discover and process them no later than the configured polling interval

### Requirement: Claimed attempts are fenced
The system MUST assign a unique fencing token to every successful job claim and MUST require the current owner and token for every subsequent state transition made by that attempt.

#### Scenario: Current worker updates progress
- **WHEN** a running worker reports progress with the active owner and fencing token
- **THEN** the job and source-document progress snapshot are updated

#### Scenario: Stale worker is rejected
- **WHEN** an expired attempt reports progress or completion after another attempt has claimed the job
- **THEN** its conditional update affects no rows and it cannot publish a ready version or overwrite the replacement attempt

### Requirement: Lease heartbeat is independent from progress
The system SHALL renew an active lease on a dedicated schedule that does not depend on parsing, embedding, indexing, or progress callbacks.

#### Scenario: Long operation emits no progress
- **WHEN** a claimed parsing or remote call lasts longer than one heartbeat interval without progress events
- **THEN** the lease remains owned by the active attempt and is not eligible for reclaim

#### Scenario: Heartbeat loses ownership
- **WHEN** a heartbeat conditional update finds that the owner or token no longer matches
- **THEN** the attempt is marked stale and cannot complete or fail the job

### Requirement: Publication is atomic and fenced
The system MUST atomically transition the current fenced job to success and publish its ingest version as the source document's ready version.

#### Scenario: Successful publication
- **WHEN** all required index writes succeed and the worker still owns the lease
- **THEN** the job becomes `SUCCEEDED` and the source document exposes the new ready version in the same database transaction

#### Scenario: Ownership changes before publication
- **WHEN** the job owner or fencing token changes before completion
- **THEN** neither job success nor source-document ready-version publication is committed by the stale worker

### Requirement: Progress persistence is throttled
The system SHALL persist phase changes and completion immediately while throttling intermediate progress by configurable elapsed-time and percentage thresholds.

#### Scenario: Repeated small progress events
- **WHEN** multiple events remain within both the time and percentage thresholds
- **THEN** only the first eligible event is persisted

#### Scenario: Phase changes
- **WHEN** the ingestion phase changes
- **THEN** the new phase is persisted immediately regardless of throttle thresholds

### Requirement: PgVector connections are pooled
The system SHALL construct the PgVector embedding store with a dedicated HikariCP datasource whose pool limits and timeouts are externally configurable.

#### Scenario: PgVector store initialization
- **WHEN** RAG configuration creates the PgVector embedding store
- **THEN** it uses the qualified pooled PostgreSQL datasource rather than the host-based unpooled builder

#### Scenario: Batch write optimization
- **WHEN** the PostgreSQL datasource is initialized
- **THEN** batched insert rewriting is enabled for the JDBC driver
