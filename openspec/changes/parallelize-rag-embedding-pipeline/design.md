## Context

The ingestion runtime now processes a fixed number of documents concurrently and PgVector uses a connection pool. Within each document, however, `DocumentPreprocessingService` invokes `EmbeddingModel.embedAll` sequentially, stores every returned vector in `allEmbeddings`, and writes PgVector only after all remote calls complete. Raising document-worker count alone therefore increases memory while remote and database I/O remain serialized.

The embedding model is a shared immutable LangChain4j client suitable for concurrent requests, but provider quotas and heap usage require explicit global and per-document bounds. Versioned ingestion already hides partial writes and cleans the staged version on failure, so incremental PgVector writes remain compatible with publication semantics.

## Goals / Non-Goals

**Goals:**

- Bound total concurrent embedding calls and queued embedding work across all documents.
- Keep only a configurable number of embedding batches in flight per document.
- Start PgVector writes as embedding batches complete while later embedding requests remain active.
- Preserve `embeddingBatchSize` and independent `vectorWriteBatchSize` behavior.
- Cancel remaining work promptly after a batch failure or worker interruption.
- Keep progress monotonic and metrics correct under concurrent callbacks.

**Non-Goals:**

- Token-aware dynamic batch sizing or provider-specific rate limiting.
- Streaming document parsing or removing the in-memory text-segment list.
- Concurrent PgVector writers within one document.
- Running Elasticsearch indexing concurrently with the embedding pipeline.
- Cross-document embedding caches or unchanged-chunk reuse.

## Decisions

### Dedicated globally bounded executor

Add a fixed-size `documentEmbeddingExecutor` whose core and maximum size equal `embeddingConcurrency`. Its queue capacity is configurable and finite. A custom rejection policy blocks the submitting document worker until queue capacity becomes available; it MUST NOT run the embedding call on the document worker because caller-runs would exceed the declared global embedding concurrency.

This executor is separate from document workers and persistence executors, so slow provider calls cannot consume worker-management or chat-persistence threads.

### Sliding per-document submission window

Each document uses an `ExecutorCompletionService` and submits at most `embeddingMaxInFlightPerDocument` batches before consuming a result. Every consumed result permits one additional submission until all batches are complete. The effective per-document window is clamped to global concurrency.

This sliding window is preferred over submitting every batch up front because a bounded executor queue alone does not bound completed results waiting in an unbounded completion queue.

### Incremental vector accumulator

Completed embedding batches are paired with their original segments and fed to a document-local accumulator. The accumulator appends items in completion order and flushes exactly `vectorWriteBatchSize` items to PgVector, with one final partial flush. It never retains `vectorWriteBatchSize` or more unwritten embeddings after a flush.

PgVector writes remain single-threaded per document. While the document worker writes one vector batch, already submitted embedding calls continue on the embedding executor, producing I/O overlap without concurrent writes for the same version.

### Progress and failure semantics

Embedding progress increments when a completed batch is consumed. Vector progress is reported once all incremental PgVector writes have completed, avoiding alternating phase values when completion order differs from write order. Elasticsearch then runs as the final indexing stage as before.

All submitted futures are tracked. On interruption or the first failed future, outstanding futures are cancelled, the original cause is propagated, and no further result is persisted by the document worker. Already persisted versioned chunks remain hidden and are removed by the existing job failure path.

### Concurrent metrics safety

Embedding duration is recorded by executor threads, so `IngestionMetrics` mutation and access methods become synchronized. Progress persistence remains on the document worker and is already throttled and fenced.

## Risks / Trade-offs

- [Provider returns 429 under concurrency] -> Start with conservative defaults, keep concurrency externally configurable, and add provider-aware rate limiting in a separate change if metrics show throttling.
- [Blocking rejection ties up document workers] -> This is intentional backpressure; the finite queue prevents memory growth and fixed document-worker count caps blocked producers.
- [One document can temporarily occupy several executor slots] -> Clamp the per-document window and default it below global concurrency so other documents retain capacity.
- [Cancellation may not abort an already transmitted HTTP request] -> Embedding tasks never write storage; late results are discarded after the owning document worker fails.
- [Completion order changes vector row order] -> Chunk identity and ordering are metadata-based, so persistence order has no retrieval semantics.

## Migration Plan

1. Deploy new configuration with global concurrency four, queue capacity eight, and per-document in-flight two.
2. Monitor embedding latency, 429 rate, job throughput, executor activity, queue depth, heap, and PgVector pool waits.
3. Reduce concurrency to one to restore effectively sequential remote calls without reverting code.

## Open Questions

- Production concurrency must be tuned against the embedding provider's RPM/TPM limits using load tests; defaults are starting values, not capacity guarantees.
