## 1. Schema And Configuration

- [x] 1.1 Add the nullable per-attempt `lease_token` column to fresh-install and upgrade SQL, and map it on `DocumentIngestJob`.
- [x] 1.2 Replace document executor core/max/queue settings with fixed worker, heartbeat, and progress-throttle properties in code and YAML examples.
- [x] 1.3 Add configurable PgVector HikariCP properties and construct the store from a qualified pooled datasource.

## 2. Fenced Worker Runtime

- [x] 2.1 Extend conditional claim and add heartbeat mapper operations using owner plus fencing token.
- [x] 2.2 Replace queued batch drainers with fixed long-lived worker loops and graceful wake/shutdown behavior.
- [x] 2.3 Add an independent per-claim heartbeat guard and reject state changes after ownership is lost.
- [x] 2.4 Make success publication transactional and fenced, and fence retry/failure transitions without allowing stale cleanup.

## 3. Progress Persistence

- [x] 3.1 Implement a configurable per-job progress reporter that throttles intermediate events but forwards phase changes and completion.
- [x] 3.2 Make progress persistence conditional on the active fence and remove the job read-back round trip.

## 4. Verification

- [x] 4.1 Add unit tests for fixed worker startup, fenced claims/heartbeats, stale progress/completion rejection, and progress throttling.
- [x] 4.2 Add configuration tests for the dedicated PgVector HikariCP datasource and batched-insert rewrite property.
- [x] 4.3 Run focused ingestion tests and the full backend Maven test suite; document any environment-dependent failures.
