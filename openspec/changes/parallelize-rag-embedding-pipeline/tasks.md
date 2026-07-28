## 1. Executor And Configuration

- [x] 1.1 Add global embedding concurrency, queue capacity, and per-document in-flight properties to ingestion configuration and YAML examples.
- [x] 1.2 Add a dedicated fixed-size embedding executor with a finite queue and shutdown-aware blocking backpressure.

## 2. Bounded Pipeline

- [x] 2.1 Refactor embedding submission to use a completion service with a bounded per-document sliding window.
- [x] 2.2 Add a bounded vector accumulator that preserves independent PgVector write batch sizing and flushes the final partial batch.
- [x] 2.3 Cancel outstanding futures and propagate batch failures or interruption without persisting later results.
- [x] 2.4 Make ingestion metrics safe for concurrent embedding task updates and keep progress monotonic.

## 3. Verification

- [x] 3.1 Add tests for actual concurrent embedding, per-document bounds, vector batch accumulation, final partial flush, and failure cancellation.
- [x] 3.2 Run focused ingestion tests and the full backend Maven test suite.
