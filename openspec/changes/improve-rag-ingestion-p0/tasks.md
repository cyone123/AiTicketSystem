## 1. Data Model and Configuration

- [x] 1.1 Add a SQL migration for `document_ingest_job` with document id, status, phase, attempt count, progress, ingest version, lease owner, lease expiry, error summary, and timestamps.
- [x] 1.2 Add any required `source_document` columns for ingestion status details, current ready ingest version, failure summary, and progress display.
- [x] 1.3 Add Java constants or enums for ingestion job statuses and phases.
- [x] 1.4 Add backend configuration properties for ingestion executor capacity, queue capacity, lease timeout, retry limit, embedding batch size, vector write batch size, Elasticsearch bulk batch size, and max chunk count.

## 2. Job Submission and Document Status

- [x] 2.1 Replace direct synchronous ingestion submission in `SourceDocumentServiceImpl.ingest` with create-or-return-active ingestion job behavior.
- [x] 2.2 Update `DocumentController` ingestion response to return job metadata instead of only `Result.success()`.
- [x] 2.3 Add a service method to query ingestion job status and expose it through an API or document list response.
- [x] 2.4 Ensure missing documents, deleted documents, and unsupported statuses return clear business errors.
- [x] 2.5 Update upload/list VO objects if needed so admins can see ingestion state and failure summary.

## 3. Worker, Lease, and Idempotency

- [x] 3.1 Add a dedicated `documentIngestExecutor` separate from servlet threads and `aiMessagePersistExecutor`.
- [x] 3.2 Implement conditional job claiming with `lease_owner` and `lease_until` so only one worker can process a job.
- [x] 3.3 Implement active-job detection for each document across pending, running, and retry-waiting states.
- [x] 3.4 Implement retry accounting and failed-job finalization when attempts are exhausted.
- [x] 3.5 Add a startup or scheduled worker trigger that can process durable pending jobs after application restart.

## 4. Staged Index Versioning

- [x] 4.1 Generate an ingestion version for each job and attach it to every chunk metadata record written to PgVector and Elasticsearch.
- [x] 4.2 Update re-ingestion flow so old chunks are not deleted before the new version is fully written.
- [x] 4.3 Publish the new version as the source document's current ready version only after all required writes succeed.
- [x] 4.4 Update retrieval filtering if needed so local RAG uses only the current ready version of each document.
- [x] 4.5 Implement cleanup for older completed versions after successful publish.
- [x] 4.6 Ensure document deletion removes all versions from PgVector and Elasticsearch.

## 5. Batched Ingestion Pipeline

- [x] 5.1 Refactor `DocumentPreprocessingService.ingestWithPreprocessing` so preprocessing is separated from embedding and index persistence.
- [x] 5.2 Process embedding calls in configurable batches and update job progress after each successful batch.
- [x] 5.3 Write PgVector embeddings in configurable batches rather than one whole-document write.
- [x] 5.4 Write Elasticsearch bulk requests in configurable batches and avoid per-bulk forced refresh during ingestion.
- [x] 5.5 Enforce max chunk count and fail the job cleanly when a document exceeds configured limits.
- [x] 5.6 Mark RAG evaluation cases review-needed only after successful re-ingestion or deletion.

## 6. Failure Handling and Recovery

- [x] 6.1 On ingestion failure, record phase, error summary, attempt count, and timestamps on the job.
- [x] 6.2 Preserve the previous ready version when re-ingestion fails.
- [x] 6.3 Clean failed staged chunks immediately or mark them for cleanup without exposing them to retrieval.
- [x] 6.4 Ensure source document status becomes `FAILED` only when no previous ready version remains available.
- [x] 6.5 Ensure source document status remains or returns to `READY` when a failed re-ingestion has a previous ready version.

## 7. Tests and Validation

- [x] 7.1 Add unit tests for create-or-return-active job submission and concurrent submission behavior.
- [x] 7.2 Add unit tests for job claiming, lease expiry, retry exhaustion, and restart reclaim behavior.
- [x] 7.3 Add tests proving re-ingestion failure preserves previous ready chunks.
- [x] 7.4 Add tests for embedding batch splitting and progress updates.
- [x] 7.5 Add tests for Elasticsearch bulk batching without forced refresh per batch.
- [x] 7.6 Add integration or service-level tests for successful upload-to-ready ingestion flow.
- [x] 7.7 Run `mvn test` from `backend/` and document any environment-dependent failures.
