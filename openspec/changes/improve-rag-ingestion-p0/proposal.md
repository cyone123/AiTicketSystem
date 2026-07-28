## Why

The current RAG document ingestion path runs parsing, preprocessing, embedding, PgVector writes, Elasticsearch writes, and status updates synchronously in the HTTP request. This makes large documents and concurrent ingestion fragile: requests can time out, Web threads are occupied, failures are hard to retry, and re-ingestion can delete old searchable chunks before the replacement index is ready.

This change introduces a production-grade P0 ingestion pipeline that makes document ingestion asynchronous, bounded, observable, idempotent, and recoverable while preserving the existing upload and retrieval behavior.

## What Changes

- Add an asynchronous document ingestion job lifecycle for uploaded source documents.
- Return quickly from ingestion requests after creating or reusing an ingestion job instead of processing the whole document inline.
- Track ingestion progress, phase, attempts, lock lease, started/finished time, and failure reason.
- Ensure only one active ingestion job can process a given document at a time.
- Replace the current delete-then-write re-ingestion flow with versioned/index-staged writes so the previous ready chunks remain searchable until the replacement completes.
- Batch embedding and index writes so large documents do not require one all-or-nothing model call or database write.
- Add a dedicated ingestion executor/worker path separate from web request handling and AI message persistence.
- Keep existing document upload, listing, deletion, RAG retrieval, PgVector, and optional Elasticsearch BM25 concepts, but strengthen their ingestion consistency semantics.

## Capabilities

### New Capabilities

- `rag-ingestion-pipeline`: Covers asynchronous document ingestion jobs, status transitions, idempotency, batching, failure handling, and dedicated worker execution.

### Modified Capabilities

- `hybrid-rag-retrieval`: Re-ingestion and deletion semantics change so PgVector and Elasticsearch remain synchronized through staged/versioned writes rather than deleting old chunks before new chunks are ready.

## Impact

- Backend APIs under `DocumentController` and `ISourceDocumentService` for ingestion submission and job/progress lookup.
- Backend ingestion classes: `EmbeddingStoreIngestorUtils`, `DocumentPreprocessingService`, `ElasticsearchChunkIndexService`, and related tests.
- Source document persistence: new job table or equivalent durable task state, plus source document status/error/progress fields if needed.
- PgVector and Elasticsearch chunk metadata: add ingestion version/job metadata for staged writes and cleanup.
- Configuration: ingestion executor size, queue capacity, batch sizes, retry limits, lease timeout, max concurrent jobs, and max document/chunk limits.
- RAG evaluation review workflow continues marking affected cases review-needed after a successful re-ingestion or deletion.
