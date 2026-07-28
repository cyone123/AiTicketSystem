## Why

The durable ingestion pipeline currently relies on progress callbacks to renew leases, allows stale workers to update a reclaimed job, and normally runs only the executor core threads because drain tasks queue before the pool expands. PgVector writes also use an unpooled datasource, while every batch progress callback produces multiple database round trips. These constraints limit safe concurrency and can duplicate expensive embedding work.

## What Changes

- Add a per-claim fencing token and require the current lease owner and token for heartbeat, progress, completion, retry, and terminal failure transitions.
- Run independent lease heartbeats so long parsing or remote calls do not lose ownership when no progress event is emitted.
- Replace queued batch drainers with a fixed number of worker loops that atomically claim and process one job at a time.
- Persist progress through a time/percentage throttle while keeping lease renewal independent from progress visibility.
- Construct the LangChain4j PgVector store with a dedicated HikariCP datasource and configurable pool settings.
- Add focused tests for stale-worker rejection, heartbeat renewal, fixed-worker scheduling, progress throttling, and datasource configuration.

## Capabilities

### New Capabilities

- `rag-ingestion-worker-runtime`: Safe fixed-concurrency document ingestion with fenced leases, independent heartbeats, throttled progress, and pooled PgVector connections.

### Modified Capabilities


## Impact

- Backend ingestion job schema and SQL migration.
- `DocumentIngestJobService`, its mapper, executor configuration, and ingestion properties.
- PgVector bean construction and embedding-store configuration.
- Backend unit and service tests.
- No controller API or frontend contract changes.
