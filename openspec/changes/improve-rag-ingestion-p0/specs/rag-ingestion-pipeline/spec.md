## ADDED Requirements

### Requirement: Document ingestion is submitted as a durable job
The system SHALL create or reuse a durable ingestion job when document ingestion is requested, and it SHALL return job metadata without running the full ingestion pipeline in the HTTP request thread.

#### Scenario: Submit ingestion for uploaded document
- **WHEN** an admin requests ingestion for an uploaded source document
- **THEN** the system creates a durable ingestion job for that document
- **AND** the API response includes the job identifier and current job status

#### Scenario: Submit ingestion while active job exists
- **WHEN** an admin requests ingestion for a source document that already has an active ingestion job
- **THEN** the system returns the existing active job instead of creating a duplicate job

#### Scenario: Missing document rejected
- **WHEN** ingestion is requested for a document id that does not exist
- **THEN** the system rejects the request with a clear business error

### Requirement: Ingestion jobs expose lifecycle status and progress
The system SHALL track ingestion job status, phase, attempt count, progress, lease information, timestamps, and failure summaries.

#### Scenario: Job enters processing
- **WHEN** a worker claims a pending ingestion job
- **THEN** the job status becomes running
- **AND** the related source document status becomes ingesting

#### Scenario: Job records progress
- **WHEN** the worker completes a parsing, preprocessing, embedding, vector indexing, or BM25 indexing phase
- **THEN** the job records the current phase and progress values

#### Scenario: Job succeeds
- **WHEN** all required ingestion phases complete successfully
- **THEN** the job status becomes succeeded
- **AND** the related source document status becomes ready

#### Scenario: Job fails
- **WHEN** ingestion fails with a non-recoverable error or exhausts retry attempts
- **THEN** the job status becomes failed
- **AND** the related source document status becomes failed only when no previous ready version remains available
- **AND** the job records a failure summary suitable for admin troubleshooting

### Requirement: Ingestion workers claim jobs with bounded concurrency
The system SHALL process ingestion jobs through a dedicated bounded executor or worker path, separate from servlet request threads and AI message persistence threads.

#### Scenario: Worker claims pending job
- **WHEN** an ingestion worker is available and a pending job exists
- **THEN** the worker claims the job using a conditional lease update
- **AND** another worker cannot claim the same job while the lease is valid

#### Scenario: Executor queue is full
- **WHEN** ingestion job submission succeeds but the dedicated executor cannot immediately accept more work
- **THEN** the job remains pending in durable storage for later worker processing

#### Scenario: Worker process restarts
- **WHEN** the backend restarts while a job lease is expired
- **THEN** a worker can reclaim the job according to retry and lease rules

### Requirement: Ingestion is idempotent per source document
The system SHALL prevent duplicate active ingestion work for the same source document.

#### Scenario: Concurrent submissions
- **WHEN** two ingestion requests for the same source document arrive concurrently
- **THEN** at most one active ingestion job is created
- **AND** both callers can observe the same active job result

#### Scenario: Retry failed job
- **WHEN** an admin retries ingestion after a failed job
- **THEN** the system creates a new job or reactivates the failed job according to the retry policy
- **AND** no active job for the same document is bypassed

### Requirement: Embedding and index writes are batched
The system SHALL process embedding, PgVector writes, and Elasticsearch writes in configurable bounded batches.

#### Scenario: Large document embedding
- **WHEN** preprocessing produces more chunks than the configured embedding batch size
- **THEN** the system calls the embedding model in multiple batches
- **AND** records progress after successful batch completion

#### Scenario: Vector store write batching
- **WHEN** embeddings are produced for a batch of chunks
- **THEN** the system writes that batch to PgVector without waiting for all document chunks to be embedded first

#### Scenario: Elasticsearch write batching
- **WHEN** BM25 indexing is enabled and chunks are ready for indexing
- **THEN** the system writes Elasticsearch bulk requests in bounded batches

### Requirement: Ingestion configuration is externally tunable
The system SHALL expose ingestion limits and worker settings through backend configuration.

#### Scenario: Configure worker capacity
- **WHEN** the backend starts
- **THEN** ingestion executor core size, max size, queue capacity, lease timeout, retry limit, and batch sizes are loaded from configuration

#### Scenario: Reject oversized workload
- **WHEN** an uploaded document or generated chunk count exceeds configured ingestion limits
- **THEN** the system fails the ingestion job with a clear limit error
- **AND** does not partially publish a new ready index version
