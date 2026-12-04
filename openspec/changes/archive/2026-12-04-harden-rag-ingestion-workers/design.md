## Context

Document ingestion is durable in MySQL and already uses optimistic lease claiming, but executor submissions represent drainers rather than document work. A drainer processes several candidates serially, queued drainers prevent the configured maximum pool size from activating, and concurrent drainers repeatedly select the same candidates. Lease renewal is coupled to visible progress and state changes only identify the job id, so an expired worker can race a replacement worker. PgVector is constructed through LangChain4j's host builder, which uses an unpooled PostgreSQL datasource.

The implementation must preserve ready-version publication: partially written versions remain hidden, a stale worker cannot publish, and a failed re-ingestion must not remove the previous ready version. Existing uncommitted preprocessing batching changes must remain intact.

## Goals / Non-Goals

**Goals:**

- Bound document concurrency to a configurable, fixed number of long-lived workers.
- Fence every claimed attempt with a unique token and renew leases independently of progress.
- Make final job success and source-document version publication atomic in MySQL.
- Reduce progress persistence round trips without reducing lease safety.
- Reuse PostgreSQL connections through a dedicated, configurable HikariCP pool.
- Preserve durable polling, retry, staged-version cleanup, and existing APIs.

**Non-Goals:**

- Parallelizing embedding calls within one document.
- Adding a message broker or replacing the MySQL job table.
- Changing chunking, embedding models, retrieval behavior, or frontend APIs.
- Replacing LangChain4j's PgVector store or implementing PostgreSQL COPY.

## Decisions

### Fixed long-lived workers

The document executor will have `corePoolSize == maxPoolSize == workerCount` and no queue. At application readiness the service submits exactly `workerCount` loops. Each loop selects and conditionally claims one candidate, processes it, then looks for another. When no job exists it waits on a condition with the configured poll delay; submission and the scheduled poll signal all waiters.

This model is chosen over one executor task per submitted job because jobs are durable DB records, not an in-memory queue. It keeps concurrency exact, avoids duplicate queued drainers, and naturally drains restart backlog.

### Per-attempt fencing token

Every successful claim writes a new random `lease_token`. Heartbeat, progress, retry, terminal failure, and success transitions require `id`, `status=RUNNING`, `lease_owner`, and `lease_token`. A zero-row conditional update means ownership was lost and the stale worker stops making state changes.

The token is per attempt rather than per application instance because the same instance can reclaim an expired job. `lease_owner` remains useful for operations visibility, while the token supplies attempt-level fencing.

### Independent heartbeat and atomic publication

A dedicated scheduled executor renews each active claim at a fixed interval shorter than the lease timeout. Progress callbacks do not extend the lease. Heartbeat loss is recorded in a guard checked by progress and before publication.

Successful completion uses a short `TransactionTemplate` transaction: conditionally transition the fenced job to `SUCCEEDED`, then publish `ready_ingest_version` on `source_document`. If the conditional transition loses, the transaction does not publish. Previous-version cleanup and evaluation invalidation run after commit and cannot turn an already published ingestion into a failed job.

### Throttled visible progress

A per-job reporter forwards the first event, phase changes, completion events, and events that cross either the configured time interval or percentage delta. Persisting progress updates the job conditionally and writes the source snapshot directly from known job data, removing the read-back query.

### Dedicated pooled PgVector datasource

RAG configuration will build a qualified Hikari datasource from `embedding-store` properties and pass it to `PgVectorEmbeddingStore.datasourceBuilder()`. The pool is separate from the MySQL datasource and enables PostgreSQL JDBC batched-insert rewriting. Pool size remains independently configurable so ingestion and retrieval capacity can be tuned without changing worker count.

## Risks / Trade-offs

- [Workers are long-lived executor tasks] -> Use a dedicated executor, interruptible condition waits, and a pre-destroy signal for graceful shutdown.
- [A DB outage can prevent heartbeat renewal] -> Final writes remain fenced; the worker may waste work but cannot publish after another claim wins.
- [Multiple instances can select the same candidate before claim] -> The conditional claim is authoritative; losing workers immediately retry. `SKIP LOCKED` can be added later if claim contention becomes measurable.
- [Progress appears less granular] -> Phase changes and completion remain immediate; interval and percentage thresholds are configurable.
- [Pool sizing can starve retrieval or overload PostgreSQL] -> Default the pool above worker count, expose all pool limits, and verify connection-wait metrics under load.

## Migration Plan

1. Add nullable `lease_token` to `document_ingest_job`; existing pending and running rows remain claimable after lease expiry.
2. Deploy the application with fixed workers and fencing. New claims populate tokens.
3. Monitor retry counts, expired-lease reclaims, worker activity, PostgreSQL pool waits, and ingestion latency.
4. Roll back application code if necessary; the nullable column is backward compatible and can remain.

## Open Questions

- Production worker count and PgVector pool size must be finalized from provider quota and load-test results; defaults are conservative starting values.
