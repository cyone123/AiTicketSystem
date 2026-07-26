# CLAUDE.md

## Project Overview

AiTicketSystem is an enterprise smart ticket + knowledge-base Q&A system (企业智能工单问答系统). Employees chat with an AI assistant backed by RAG over a company knowledge base, optionally search the web, submit/track tickets; admins manage models, prompts, documents, sessions, and statistics.

Two independent projects with own git history:
- `backend/` — Spring Boot 3.5.6 / Java 21, LangChain4j for AI/RAG, MyBatis-Plus + MySQL, Redis, PgVector, Elasticsearch, MinIO.
- `frontend/` — Vue 3 + Vite + Element Plus + Pinia + Vue Router.

## Commands

### Backend (run from `backend/`, no Maven wrapper — use a locally installed `mvn`)
```sh
mvn spring-boot:run          # port 8080
mvn test                     # includes TicketWorkflowServiceTest
mvn test -Dtest=TicketWorkflowServiceTest#method  # single test method
```
Only `com.smartticket.controller` under `/api/**` is scanned by OpenAPI/knife4j.

### Frontend (run from `frontend/`)
```sh
npm install
npm run dev      # proxies /api -> http://localhost:8080 (strips /api)
npm run lint     # eslint --fix --cache
```

## Architecture

### Request/auth flow
- All endpoints require a JWT in `Authorization` except `/user/login` and `/user/register` (`WebMvcConfig` + `JwtTokenInterceptor`). The interceptor stashes `userId` in `BaseContext` (ThreadLocal).
- Frontend attaches the token via axios in `src/utils/http.js`; a 401 clears the store and redirects to `/login`. Routes: `/` chat, `/admin/*` (guarded by `role === 'admin'`), `/login`.
- Creation/actions use `BaseContext.getCurrentId()`, never a frontend-supplied `userId`.

### Ticket workflow/state machine
- The ticket lifecycle is guarded by `TicketWorkflowService`; do **not** update `ticket.status` directly. All create/assign/reassign/reply/resolve/cancel flows go through it for validation, optimistic locking, and `ticket_status_history` writes.
- `TicketStatus`: `NEW=1`, `ASSIGNED=2`, `IN_PROGRESS=3`, `CLOSED=4`, `CANCELLED=5`. `TicketAction`: `CREATE`, `ASSIGN`, `REASSIGN`, `REPLY`, `RESOLVE`, `CANCEL`. `ticket.version` is for optimistic locking — failed updates surface as “工单状态已变化，请刷新后重试”.
- `ticket_reply` is append-only (detail APIs return `replies` + `statusHistories`). Action endpoints: `/ticket/{ticketId}/{assign|reassign|reply|resolve|cancel}`. Employees can only cancel/view their own non-terminal tickets.
- Apply `backend/src/main/resources/sql/ticket-state-machine.sql` against an existing DB (migrates old `3/4` → `CLOSED/CANCELLED`).

### AI chat + RAG
The pipeline lives in `backend/.../ai/`. `AiChatController` exposes `GET /chat` (knowledge base) and `GET /chat/webSearch`, both streaming `Flux<String>`.
- `MainAiServiceImpl` is a **stateless** `@Component`: the controller passes `modelId` + `RetrievalAugmentor` as method args. Do NOT reintroduce shared mutable setter state — it caused cross-request races.
- `AiModelFactory` holds a thread-safe `ConcurrentHashMap<modelId, StreamingChatModel>`, seeded with a `"default"` (`AiModelFactory.DEFAULT_MODEL_ID`) from `application.yaml`, then DB-configured models (`model_config`, status=1). Bad individual configs are skipped so one can't abort boot. `build()` supports OpenAI-compatible `openai`/`deepseek`/`qwen`; throws on other types — add a `switch` branch for a non-OpenAI provider.
- **Hot-reload**: `ModelConfigServiceImpl` keeps factory in sync on add/update/enable/delete, **DB-first then cache**, `@Transactional(rollbackFor)`. `AiModelFactory.reload()` rebuilds the whole map as an ops fallback.
- `RetrievalAugmentor` (`RagConfiguration`): an LLM `QueryRouter` asks whether the question relates to the knowledge base; "否" → no retrievers, otherwise routes to **both** vector (PgVector) and BM25 (Elasticsearch) retrievers. Results fuse via RRF (`RrfContentAggregator`), then optionally re-rank via Cohere, wrapped by `ResilientContentAggregator` (reranker failure → RRF-only). Both retrievers filter to ready-version chunks (`ReadyDocumentContentRetriever`). Plus a `CompressingQueryTransformer` and a shared `ContentInjector`. `webSearchRetrievalAugmentor` (SearchApi/bing) is separate, no aggregator.
- `StreamingReactor.flex()` bridges callback-based `StreamingChatModel` to a Reactor `Flux`. On completion it emits a sentinel `"__TOKEN_USAGE__<n>"` chunk — filtered from the user stream, used for token accounting. The frontend (`AiAsk.vue`) reads via native `fetch` + `ReadableStream` (not axios) and must also strip this marker. `onError` uses `sink.error`; a `started` flag wraps post-token errors as `StreamAlreadyStartedException` so retry/fallback skip them (re-running would duplicate output).
- **Response metrics**: `ChatMetrics` (`ai/metrics/`) is created per turn in `MainAiServiceImpl` and threaded through `ResilientChatExecutor` → `StreamingReactor`, which records one `onModelAttempt` per (re)subscription — so retries and fallback are counted. `chat()` times memory load + retrieval, `doOnComplete`/`doOnError`/`doOnCancel` finalize it, and `logSummary()` emits exactly one line (guarded by an `AtomicBoolean`) with `ttftMs` (end-to-end first token), `modelTtftMs` (first token measured from the successful attempt's start), `memoryLoadMs`, `retrievalMs`, `generationMs`, `totalMs`, `modelAttempts`, chunk/char counts, throughput, and input/output/total tokens. `status` is `SUCCESS`/`FAILED`/`CANCELLED` (client-aborted streams don't count as failures). `evaluateStructured()` logs the same line with `scene=EVALUATION`. TTFT + total duration also land in `model_call_log` (`ttft_ms`, `total_duration_ms`) via the aspect — apply `backend/src/main/resources/sql/model-call-log-latency.sql`; both are NULL for pre-migration rows.

### Resilience (model call fault tolerance)
- `ResilienceConfiguration` defines per-`modelId` Resilience4j breaker + retry registries (one failing model doesn't trip others). Breaker: count window 10, ≥50% opens, 30s open → half-open. Retry: 3 attempts, exp backoff, ignores `StreamAlreadyStartedException`.
- `ResilientChatExecutor.execute()`: **retry inner, breaker outer** (breaker sees post-retry outcome). `MainAiServiceImpl.streamWithFallback()` does `onErrorResume` to **auto-degrade to the default model** when a non-default model exhausts retries / breaker open. No fallback if already targeting `default` or stream already started.

### Chat memory & async persistence
- Memory persists in Redis via `PersistentChatMemoryStore`, wrapped in `MessageWindowChatMemory` (max 100) by `ChatMemoryConfiguration`. **`memoryId` = `userId:sessionId`** — parsed by substring in several places (`AiMessageAspect`, feedback); preserve it.
- `AiMessageAspect` `@AfterReturning` on `aiStreamDone(...)`: appends AI message to memory, bumps a Redis token counter, writes `ModelCallLog` (incl. `ttft_ms` / `total_duration_ms` from the turn's `ChatMetricsSnapshot`), pre-creates `MessageFeedback` — DB writes on the `aiMessagePersistExecutor` async pool (`AsyncConfig`). The metrics travel as a **non-null `ChatMetricsSnapshot` record**, not loose `Long`s: AspectJ `args()` binding does not match a null argument, so a null TTFT would silently skip the whole advice.

### Document ingestion — durable async job model
- Upload → MinIO + a `SourceDocument` (UPLOADED). `DocumentController` → `DocumentIngestJobService.submit(documentId)` inserts a durable `document_ingest_job` and returns immediately; frontend polls phase/progress. **No longer synchronous-in-request.**
- `DocumentIngestJobService` runs long-lived `workerLoop()` consumers off `documentIngestExecutor`; started once on `ApplicationReadyEvent` (each instance spins up `workerCount` loops, gated by `workersStarted`), and nudged by a 5s `@Scheduled` poll (`rag.ingestion.poll-delay-ms`) plus `triggerAsync()` `Condition` signaling. Workers claim jobs via `claimJob(...)` with an optimistic lease (`lease_owner` + `lease_token` UUID + `lease_until` + per-instance `workerId = hostname-uuid`); stranded-on-crash jobs are reclaimed once the lease expires.
- **Lease fencing**: every status-mutating DB write goes through `fencedUpdate(job)` — `WHERE id=? AND status=RUNNING AND lease_owner=? AND lease_token=?` — so a stale attempt that lost the lease can never overwrite the new owner. A `LeaseGuard` runs a heartbeat on `documentIngestHeartbeatExecutor` (interval ≤ `leaseTimeout/3`); `renewLease` returning 0, or a persisted progress/complete write matching 0 rows, throws `LostLeaseException` and the worker abandons the attempt cleanly (no `failJob`). `triggerAfterCommit()` defers the wake until the TX commits so a rolled-back submit doesn't waste a poll.
- An `ingest_version` UUID stamps every chunk (PgVector + ES). On success `completeJob` (fenced) sets `ready_ingest_version` then deletes the **previous** version's vectors; on failure `failJob` deletes the current version's. `ReadyDocumentContentRetriever` serves only `ready_ingest_version` chunks, so half-ingested docs are never served. Retries → `RETRY_WAITING` up to `retry-limit` → terminal `FAILED`.
- **Bounded concurrent embedding pipeline** (`DocumentPreprocessingService.ingestWithPreprocessing`): splits run on the main ingest thread, then an `ExecutorCompletionService` over `documentEmbeddingExecutor` submits fixed embedding batches (`embeddingBatchSize`) with a per-document in-flight cap (`min(embeddingMaxInFlightPerDocument, embeddingConcurrency)`) — bounded concurrency prevents one huge doc from starving the whole pool. A `VectorBatchAccumulator` coalesces completed embedding batches into `vectorWriteBatchSize` write batches to PgVector (`addAll` with `reWriteBatchedInserts`), then ES mirrors chunks via `ElasticsearchChunkIndexService.indexSegments`. Concurrency, queue capacity, and batch sizes all come from `DocumentIngestionProperties` (`rag.ingestion.*`).
- **Progress throttling & metrics**: `ThrottledProgressReporter` wraps the persistent reporter, coalescing intermediate reports by `progress-min-interval-ms`/`progress-min-percent` while always forwarding phase changes and completion events — avoids DB-write storms. `IngestionMetrics` accumulates per-run durations/batch counts (parsing, preprocessing, embedding, pgvector/ES writes) thread-safely; `EmbeddingStoreIngestorUtils.ingest` emits one summary log line at the end with `jobId/documentId/ingestVersion` and all timing counters.
- **Batch ingest metrics**: `POST /document/ingest/batch` only *submits* jobs, so `SourceDocumentServiceImpl.ingestBatch` registers the submitted job ids with `DocumentIngestBatchMetricsService` (returns a `batchId`, also echoed in the response VO). A `@Scheduled` sweep (`batch-metrics-poll-delay-ms`) settles a batch once every job is SUCCEEDED/FAILED — or after `batch-metrics-timeout-ms` — and logs one line with `requestedCount/submittedCount/rejectedCount/successCount/failedCount/unresolvedCount/totalDurationMs/averageDocumentDurationMs/maxDocumentDurationMs/slowestDocumentId/averageQueueWaitMs`, computed from the jobs' real `started_at`/`finished_at`. Tracking is in-memory only (bounded by `batch-metrics-max-tracked`), so a restart loses pending batches' summary lines — per-document lines are unaffected.
- Pipeline: `EmbeddingStoreIngestorUtils.ingest()` → `DocumentPreprocessingService.ingestWithPreprocessing()`: extension parser (PDFBox/POI/Tika) → `PrioritySeparatorDocumentSplitter` → clean/dedup (`TextCleaner`, `ChunkDeduplicator`) → concurrent embed to PgVector **and** mirror to Elasticsearch (`ElasticsearchChunkIndexService`) for BM25. Progress via `IngestionProgressReporter` (SUBMITTED→…→SUCCEEDED). An `IngestionRunContext` carries `jobId/ingestVersion` + batch/tuning props + reporter + metrics through the pipeline (`legacy()` for non-job callers).

### RAG trace + offline RAGAS evaluation
- `RagTraceContext` (ThreadLocal) holds a `RagTraceCollector` that records route decision, vector/bm25/fused hits, final chunk ids, and rerank scores through the turn; `MainAiServiceImpl` persists it for online turns.
- Offline eval under `RagEval*` (`dto/vo/entity/mapper/service/impl`) + `RagEvaluationController` (`/rag-evaluation/**`, admin-gated). `RagEvalDataset` holds `RagEvalCase`s; `promote-trace` turns an online trace into a case draft. An admin creates a `RagEvalRun` (model + prompt + dataset), evaluated inline (`POST /evaluate`) or **dispatched to an out-of-process worker** with `X-RAG-EVAL-WORKER-TOKEN`: `worker/runs/claim` → `/cases` → `/evaluate` per case → `/results` → `/complete|fail`. `GET /runs/compare` does A/B run diffs. Reuses the same `RetrievalAugmentor` / `evaluateStructured()`, so metrics match production.
- Apply `backend/src/main/resources/sql/rag-evaluation-system.sql` (datasets/cases/runs/results + trace tables); `rag-evaluation-seed.sql` is optional.

### Realtime statistics
- `ModelCallLogServiceImpl.getStatistics()` also returns `latencyChartData` — daily avg/P95 of `ttft_ms` and `total_duration_ms` for the last 10 days from `ModelCallLogMapper.selectDailyLatencyStats` (**one** grouped query; P95 via `percent_rank()` since MySQL 8 has no percentile aggregate). Days with no samples come back as `null` (charted as a gap, not 0). Rendered by `StatisticsDashboard.vue`, which polls every 10s — reuse the cached ECharts instances there, don't re-`init` per poll.
- `WebSocketConfig` registers a raw `/ws` handler (`ChatHandler`); `WebSocketSessionManger` tracks sessions, `WebSocketTask.sendStatistics()` broadcasts dashboard stats (`@Scheduled` cron currently commented out).

### Backend package conventions
- Layering: `controller` → `service` (`IXxxService` + `impl/XxxServiceImpl`) → `mapper` (MyBatis-Plus, XML in `resources/mapper/`). `dto`/`vo`/`entity` kept separate; responses wrapped in `Result<T>` / `PageResult<T>`. AI code under `ai/` (`config`, `service`, `tools`, `utils`).

## Gotchas
- `application.yaml` and `RagConfiguration` contain hardcoded API keys (DashScope/qwen, SearchApi, Cohere) and DB/Redis passwords — treat as real secrets; don't echo, externalize if asked.
- Default LLM: Alibaba DashScope via its OpenAI-compatible endpoint (`qwen-max`, embeddings `text-embedding-v4`, dim 1024).
- PgVector uses a **dedicated Hikari pool** (`pgVectorDataSource` bean → `PgVectorDataSourceHolder`), kept off Spring Boot's primary `DataSource` candidates so ingestion writes don't compete with MySQL/JPA connection acquisition. Configured via `embedding-store.*` (`maximumPoolSize`, `minimumIdle`, timeouts); `reWriteBatchedInserts=true` for batch vector writes.
- `application.yaml` paths (multipart upload `location`, etc.) are Windows-absolute (`D:\...`); adjust for the environment.
- Frontend streaming chat calls `fetch` directly (not axios), setting `Authorization` manually — keep that in sync with the token source in `userStore`.
