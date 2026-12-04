# rag-embedding-pipeline Specification

## Purpose

Define bounded embedding concurrency and incremental Elasticsearch writes during document indexing.

## Requirements

### Requirement: Embedding execution is globally bounded
The system SHALL execute embedding requests on a dedicated fixed-size executor and MUST bound both active requests and queued requests using external configuration.

#### Scenario: Multiple documents submit embedding work
- **WHEN** active ingestion workers collectively submit more embedding batches than the configured executor and queue capacity
- **THEN** producers apply blocking backpressure and active embedding calls never exceed the configured global concurrency

#### Scenario: Executor is shutting down
- **WHEN** an ingestion worker submits embedding work after the embedding executor begins shutdown
- **THEN** submission fails instead of blocking indefinitely or running on the document worker

### Requirement: Per-document in-flight work is bounded
The system SHALL keep no more than the configured number of unfinished embedding batches in flight for one document.

#### Scenario: Large document has many batches
- **WHEN** a document produces more batches than its in-flight limit
- **THEN** the pipeline consumes a completed batch before submitting another batch

### Requirement: Embedding and Elasticsearch persistence overlap
The system SHALL consume embedding batches as they complete and SHALL persist bounded Elasticsearch Bulk batches while later embedding requests remain eligible to execute.

#### Scenario: One embedding batch completes early
- **WHEN** one of several in-flight embedding batches completes
- **THEN** its embeddings enter the vector accumulator without waiting for every document batch to complete

#### Scenario: Vector write batch is larger than embedding batch
- **WHEN** multiple completed embedding batches are needed to reach `elasticsearch-bulk-batch-size`
- **THEN** the accumulator combines them into a full Elasticsearch Bulk write and retains only a bounded partial remainder

#### Scenario: Final vector batch is partial
- **WHEN** all embedding batches complete with fewer than `elasticsearch-bulk-batch-size` unwritten results remaining
- **THEN** the pipeline writes the remaining embeddings exactly once

### Requirement: Pipeline failures cancel outstanding work
The system MUST cancel outstanding document embedding futures and propagate the original failure when any embedding batch fails or the document worker is interrupted.

#### Scenario: One embedding request fails
- **WHEN** an in-flight embedding future completes exceptionally
- **THEN** remaining futures are cancelled, no later completed results are written by that document worker, and the ingestion job follows its existing staged-version failure cleanup

#### Scenario: Document worker is interrupted
- **WHEN** the document worker is interrupted while waiting for an embedding result
- **THEN** the interrupt flag is restored, outstanding futures are cancelled, and ingestion exits as a failure

### Requirement: Concurrent embedding metrics remain consistent
The system SHALL record embedding batch count and duration without data races when multiple executor threads finish concurrently.

#### Scenario: Concurrent metric updates
- **WHEN** multiple embedding calls record completion at the same time
- **THEN** no batch count or elapsed duration update is lost
