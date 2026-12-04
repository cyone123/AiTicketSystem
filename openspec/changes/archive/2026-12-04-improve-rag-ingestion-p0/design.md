## Context

The current document ingestion path is synchronous: `/document/ingest` loads the source file, parses it, cleans and chunks text, deletes old chunks, embeds all chunks in one call, writes PgVector and Elasticsearch indexes, and finally marks the document ready. This creates three production risks: request threads can be exhausted by long-running ingestion, transient failures force whole-document retries, and re-ingestion can remove old searchable chunks before the replacement succeeds.

The project already has `SourceDocumentStatus.UPLOADED`, `INGESTING`, `READY`, and `FAILED`, but the ingestion flow only reliably sets `READY`. The current implementation also has no durable job state, no per-document active-job guard, no staged index version, and no dedicated ingestion executor.

## Goals / Non-Goals

**Goals:**

- Make ingestion asynchronous and durable through a database-backed job lifecycle.
- Keep HTTP ingestion submission short and predictable.
- Track document and job status, progress, attempts, leases, timestamps, and failure summaries.
- Prevent concurrent active ingestion jobs for the same document.
- Preserve the previous ready index version until the replacement version is fully written.
- Process embeddings and index writes in batches.
- Run ingestion on a dedicated executor/worker path with bounded concurrency and queue capacity.

**Non-Goals:**

- Replacing PgVector, Elasticsearch, LangChain4j parsers, or the current RAG retrieval architecture.
- Introducing RabbitMQ, Kafka, or Redis Streams in P0.
- Building a full admin progress UI beyond backend status data required by this change.
- Solving chunk quality tuning, permission filtering, or RAG answer quality improvements.

## Decisions

### Use a MySQL-backed ingestion job table for P0

Add a durable `document_ingest_job` table instead of introducing an external queue. Each job records `document_id`, `status`, `phase`, `attempt_count`, `progress_current`, `progress_total`, `ingest_version`, `lease_owner`, `lease_until`, `error_message`, `create_time`, `started_at`, `finished_at`, and `update_time`.

This fits the current Spring Boot + MyBatis-Plus stack, keeps deployment simple, and enables retry/recovery after process restarts. A message queue can be introduced later without changing the high-level job contract.

### Submit jobs from the API, process jobs out of band

`/document/ingest` should become a job submission endpoint. It creates or returns an active job and returns quickly with job metadata. The actual parser/preprocessor/embed/index path runs through a dedicated worker service backed by `documentIngestExecutor`.

This separates user-facing latency from ingestion throughput and prevents ingestion from consuming servlet request threads.

### Enforce one active job per document

The service must treat `PENDING`, `RUNNING`, and retry-waiting jobs as active. Submitting ingestion for a document with an active job returns the existing job instead of creating a duplicate. Claiming a job uses conditional update semantics so only one worker instance can hold the lease.

This makes repeated button clicks and concurrent admins safe.

### Stage index writes by ingestion version

Each ingestion attempt writes chunks with an `ingest_version` or equivalent job/version metadata. The document switches to `READY` for the new version only after all required writes complete. Cleanup of old versions happens after commit.

For re-ingestion, the previous ready version remains searchable if the new job fails. This replaces the current delete-before-write behavior.

### Batch embedding and index writes

The preprocessing step may still produce the full chunk list, but embedding and storage must run in bounded batches. Batch size is configurable and should default conservatively. The job records progress after each successful batch so retries can be narrowed in future iterations.

P0 does not require perfect per-batch resume, but the implementation should structure the pipeline so batch-level resume can be added without redesign.

### Isolate ingestion execution

Add a dedicated ingestion executor with configurable core size, max size, queue capacity, and rejection policy. This executor must be separate from `aiMessagePersistExecutor` and request threads.

The executor provides bounded concurrency and backpressure. If the queue is full, job submission remains durable in the database and background polling can process it later.

## Risks / Trade-offs

- [Risk] A database-backed queue is less scalable than a real broker. -> Mitigation: keep the job model broker-friendly and use leases/statuses that can later map to a queue consumer.
- [Risk] Versioned writes add metadata and cleanup complexity. -> Mitigation: implement a simple active-version field or metadata filter first, then add scheduled cleanup for stale versions.
- [Risk] PgVector metadata filtering for active versions must be supported consistently. -> Mitigation: verify retrieval filters and metadata shape in tests before enabling staged visibility.
- [Risk] Batch retries may duplicate chunks if writes are not idempotent. -> Mitigation: use deterministic chunk identifiers derived from `documentId`, `ingestVersion`, and `chunkIndex` where supported, and cleanup failed staged versions.
- [Risk] Existing tests assume synchronous ingestion. -> Mitigation: keep a worker method that can be invoked synchronously in tests while the API submits jobs asynchronously.

## Migration Plan

1. Add database migration for `document_ingest_job` and any needed `source_document` status/error/progress/version columns.
2. Deploy code with the job table and worker disabled or low-concurrency by default.
3. Change ingestion submission to create/reuse jobs and process through the dedicated executor.
4. Add staged metadata to PgVector and Elasticsearch writes.
5. Enable cleanup of old completed versions after successful commit.
6. Validate with existing ready documents by re-ingesting one document and confirming old chunks stay searchable until the new job completes.

Rollback: stop the ingestion worker and leave existing ready documents untouched. If necessary, route `/document/ingest` back to synchronous processing temporarily, but do not delete old chunks before replacement writes complete.

## Open Questions

- Should active ingestion be triggered immediately on upload, or remain a separate admin action in P0?
- Should the first implementation expose a dedicated `/document/ingest/jobs/{id}` endpoint, or include job state in existing document list responses only?
- Should failed staged PgVector chunks be cleaned immediately on failure or by a scheduled cleanup task?
