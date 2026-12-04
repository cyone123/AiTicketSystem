## Why

Each document currently embeds every batch sequentially, waits for all embeddings to finish, retains the whole document's vectors, and only then starts PgVector writes. This leaves remote-call latency and database I/O unoverlapped and makes additional document concurrency amplify memory usage.

## What Changes

- Add a dedicated fixed-size embedding executor with a bounded queue and blocking backpressure rather than caller-runs or unbounded submission.
- Allow a configurable number of embedding requests to be in flight per document while enforcing a global concurrency limit across ingestion workers.
- Consume completed embedding batches incrementally and overlap subsequent embedding requests with PgVector batch writes.
- Preserve the independently configurable PgVector write batch size through a bounded vector accumulator instead of retaining all document embeddings.
- Cancel outstanding embedding work when any batch fails or the document worker is interrupted.
- Make ingestion metrics safe under concurrent embedding callbacks and add tests for concurrency, bounds, batching, and failure behavior.

## Capabilities

### New Capabilities

- `rag-embedding-pipeline`: Bounded concurrent embedding execution with backpressure and incremental PgVector persistence.

### Modified Capabilities


## Impact

- Backend async executor and ingestion configuration.
- `DocumentPreprocessingService` embedding and PgVector persistence flow.
- Ingestion metrics and progress behavior.
- Backend unit tests and configuration examples.
- No controller, frontend, chunking, model-selection, or storage-schema changes.
