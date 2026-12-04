# AGENTS.md

## Project Overview

AiTicketSystem is an enterprise smart ticket and knowledge-base Q&A system. Employees ask questions over company knowledge bases, optionally search the web, and submit or track tickets. Administrators manage knowledge bases, documents, models, prompts, sessions, statistics, and RAG evaluations.

The repository is a Git monorepo with independently built components.

- `backend/` uses Spring Boot 3.5.6, Java 21, LangChain4j, MyBatis-Plus, MySQL, Redis, Elasticsearch, and local or MinIO document storage.
- `frontend/` uses Vue 3, Vite, Element Plus, Pinia, and Vue Router.
- `rag_eval_worker/` contains the Python sidecar for offline RAG evaluation.
- `benchmark/` contains Locust scenarios, RAG evaluation datasets, and document-ingestion experiments.

## Commands

### Backend (run from `backend/`, no Maven wrapper — use a locally installed `mvn`)
```sh
mvn spring-boot:run          # port 8080
mvn test                     # includes TicketWorkflowServiceTest
mvn test -Dtest=TicketWorkflowServiceTest#method  # single test method
```
OpenAPI scans `com.smartticket.controller`. The template's `springdoc.paths-to-match: /api/**` does not match the controllers' unprefixed mappings. Use a filter that matches the actual controller paths for local OpenAPI discovery.

### Frontend (run from `frontend/`)
```sh
npm install
npm run dev      # proxies /api -> http://localhost:8080 (strips /api)
npm run build
npm run lint     # eslint --fix --cache
```

### RAG evaluation worker (run from `rag_eval_worker/`)
Set `RAG_EVAL_WORKER_TOKEN` to match the backend. See the [worker README](rag_eval_worker/README.md) for connection and Judge options.

```sh
python -m pip install -r requirements.txt
python -m rag_eval_worker.worker --once  # omit --once to drain pending runs until empty or a run fails
python -m pytest -q
```

### Benchmarks (run from the repository root)
Use the [benchmark guide](benchmark/README.md) for the isolated backend profile, Locust scenarios, and ingestion experiments.

## Architecture

### Request/auth flow
- `WebMvcConfig` runs `JwtTokenInterceptor` for MVC requests except `/user/login`, `/user/register`, and `/rag-evaluation/worker/**`. The interceptor reads the JWT from `Authorization` and stores the authenticated user ID in the thread-local `BaseContext`. Worker routes authenticate with `X-RAG-EVAL-WORKER-TOKEN`.
- Knowledge-base and document management, plus non-worker evaluation APIs, enforce administrator access on the backend. The frontend router also guards `/admin/*` by role.
- Axios attaches the token in `frontend/src/utils/http.js`. A 401 clears the store and redirects to `/login`. Chat uses native `fetch` and handles its response separately. Employee routes include chat (`/`) and tickets (`/ticket`).
- Ticket creation and workflow actions take the operator ID from `BaseContext.getCurrentId()`. Several existing session routes take a `userId` request parameter.

### Ticket workflow/state machine
- The ticket lifecycle is guarded by `TicketWorkflowService`; do **not** update `ticket.status` directly. All create/assign/reassign/reply/resolve/cancel flows go through it for validation, optimistic locking, and `ticket_status_history` writes.
- `TicketStatus`: `NEW=1`, `ASSIGNED=2`, `IN_PROGRESS=3`, `CLOSED=4`, `CANCELLED=5`. `TicketAction`: `CREATE`, `ASSIGN`, `REASSIGN`, `REPLY`, `RESOLVE`, `CANCEL`. `ticket.version` is for optimistic locking — failed updates surface as “工单状态已变化，请刷新后重试”.
- `ticket_reply` is append-only. The detail API returns `replies` and `statusHistories`. Workflow action routes use `/ticket/{ticketId}/{assign|reassign|reply|resolve|cancel}`. Employees may view their own tickets in any state and cancel their own non-terminal tickets.

### AI chat + RAG
The pipeline lives in `backend/.../ai/`. `AiChatController` exposes `GET /chat` (knowledge base) and `GET /chat/webSearch`, both streaming `Flux<String>`.
- `MainAiServiceImpl` is a **stateless** `@Component`: the controller passes `modelId` + `RetrievalAugmentor` as method args. Do NOT reintroduce shared mutable setter state — it caused cross-request races.
- `AiModelFactory` holds a `ConcurrentHashMap` of `modelId` to `StreamingChatModel`. It seeds `default` (`AiModelFactory.DEFAULT_MODEL_ID`) from the backend configuration, then loads enabled `model_config` rows and skips invalid individual configurations. `build()` supports OpenAI-compatible `openai`, `deepseek`, and `qwen`, plus `mock` for benchmark scenarios.
- **Hot-reload**: `ModelConfigServiceImpl` keeps factory in sync on add/update/enable/delete, **DB-first then cache**, `@Transactional(rollbackFor)`. `AiModelFactory.reload()` rebuilds the whole map as an ops fallback.
- `RagConfiguration` uses `MultiKnowledgeBaseQueryRouter` to ask a model for a structured decision over the enabled knowledge-base catalog. `LOCAL_KB` must select one or more known, enabled knowledge-base IDs. `TICKET_ESCALATION` and `NO_ANSWER` return an empty retriever list. Invalid routing is recorded as `ROUTER_ERROR` and skips retrieval for online chat. Structured evaluation treats it as an error.
- `KnowledgeBaseRetrieverFactory` builds Elasticsearch kNN and/or BM25 retrievers scoped to the selected `knowledge_base_id` values. `ReadyDocumentContentRetriever` checks candidate ownership and the published ingestion version against MySQL. The `rag.hybrid.strategy` modes are `VECTOR_ONLY`, `BM25_ONLY`, `HYBRID_RRF` (default), and `HYBRID_RERANK`. Hybrid modes use `RrfContentAggregator`. With Cohere configured in rerank mode, `ResilientContentAggregator` handles failures according to the configured policy. Knowledge-base and web-search augmentors share a content injector and use a `CompressingQueryTransformer`. Web search uses SearchApi/Bing separately.
- `StreamingReactor.flex()` bridges callback-based `StreamingChatModel` to a Reactor `Flux`. It emits `__TOKEN_USAGE__<n>` on completion when usage is available. `MainAiServiceImpl` consumes the marker for accounting and strips it before streaming to the client. `AiAsk.vue` reads via `fetch` and `ReadableStream` and retains a compatibility filter. Post-output model errors are wrapped as `StreamAlreadyStartedException` to prevent a duplicate stream on retry or fallback.
- **Response metrics**: `ChatMetrics` (`ai/metrics/`) is created per turn in `MainAiServiceImpl` and threaded through `ResilientChatExecutor` → `StreamingReactor`, which records one `onModelAttempt` per (re)subscription — so retries and fallback are counted. `chat()` times memory load + retrieval, `doOnComplete`/`doOnError`/`doOnCancel` finalize it, and `logSummary()` emits exactly one line (guarded by an `AtomicBoolean`) with `ttftMs` (end-to-end first token), `modelTtftMs` (first token measured from the successful attempt's start), `memoryLoadMs`, `retrievalMs`, `generationMs`, `totalMs`, `modelAttempts`, chunk/char counts, throughput, and input/output/total tokens. `status` is `SUCCESS`/`FAILED`/`CANCELLED` (client-aborted streams don't count as failures). `evaluateStructured()` logs the same line with `scene=EVALUATION`. TTFT + total duration also land in `model_call_log` (`ttft_ms`, `total_duration_ms`) via the aspect. Reports tolerate NULL latency values.

### Resilience (model call fault tolerance)
- `ResilienceConfiguration` supplies per-model Resilience4j breakers and retries. Breaker settings are a count window of 10, minimum 5 calls, a 50% failure threshold, and 30 seconds before half-open. Retry uses up to 3 attempts including the first, with exponential backoff from 500 ms. It ignores `StreamAlreadyStartedException`.
- `ResilientChatExecutor.execute()` applies an idle timeout (`ai.resilience.stream-idle-timeout-ms`) before the first model chunk and between chunks. A pre-output timeout can retry. A timeout after output starts becomes `StreamAlreadyStartedException`. Retry sits inside the circuit breaker so the breaker sees the final retry outcome. `MainAiServiceImpl.streamWithFallback()` can fall back from a non-default model to `default` after an eligible pre-output failure or an open breaker.

### Chat memory & async persistence
- Memory persists in Redis via `PersistentChatMemoryStore`, wrapped in `MessageWindowChatMemory` (max 100) by `ChatMemoryConfiguration`. **`memoryId` = `userId:sessionId`** — parsed by substring in several places (`AiMessageAspect`, feedback); preserve it.
- `AiMessageAspect` `@AfterReturning` on `aiStreamDone(...)`: appends AI message to memory, bumps a Redis token counter, writes `ModelCallLog`, pre-creates `MessageFeedback` — DB writes on the `aiMessagePersistExecutor` async pool (`AsyncConfig`).

### Document ingestion — durable async job model
- Upload requires an enabled `knowledgeBaseId`, stores the original file locally under `spring.servlet.multipart.location` or in MinIO according to `document.storage.backend`, and writes a `SourceDocument` in `UPLOADED` status. Indexing is a separate operation. `GET /document/ingest` and `POST /document/ingest/batch` submit durable `document_ingest_job` rows, and the frontend polls the job status and progress.
- `DocumentIngestJobService` runs long-lived `workerLoop()` consumers off `documentIngestExecutor`; started once on `ApplicationReadyEvent` (each instance spins up `workerCount` loops, gated by `workersStarted`), and nudged by a 5s `@Scheduled` poll (`rag.ingestion.poll-delay-ms`) plus `triggerAsync()` `Condition` signaling. Workers claim jobs via `claimJob(...)` with an optimistic lease (`lease_owner` + `lease_token` UUID + `lease_until` + per-instance `workerId = hostname-uuid`); stranded-on-crash jobs are reclaimed once the lease expires.
- **Lease fencing**: worker-owned progress and terminal job updates use `fencedUpdate(job)` keyed by ID, `RUNNING` status, lease owner, and lease token. MinerU parse-state updates enforce the same lease. `LeaseGuard` runs a heartbeat on `documentIngestHeartbeatExecutor` (interval at most one third of the lease timeout, with a one-second floor). A lease renewal that matches no row marks the guard lost. Ownership checks and progress or completion writes that no longer match the lease raise `IngestionLeaseLostException`, stopping the stale attempt without `failJob`. `triggerAfterCommit()` signals workers after the submission transaction commits.
- Every claimed ingestion attempt gets its own `ingest_version` on the Elasticsearch chunks. After all Bulk items succeed and the index refreshes, `completeJob` publishes `ready_ingest_version` through MySQL and the worker cleans the previous version. `failJob` cleans the failed attempt. Both retrievers enforce the published version through `ReadyDocumentContentRetriever`.
- **Bounded concurrent embedding** uses `documentEmbeddingExecutor` and the per-document in-flight cap. `VectorBatchAccumulator` groups completed embedding/segment pairs into writes of `rag.ingestion.elasticsearch-bulk-batch-size`. Each Elasticsearch document contains the text, metadata, and embedding.
- **Progress throttling & metrics**: `ThrottledProgressReporter` wraps the persistent reporter, coalescing intermediate reports by `progress-min-interval-ms`/`progress-min-percent` while always forwarding phase changes and completion events — avoids DB-write storms. `IngestionMetrics` accumulates per-run durations/batch counts (parsing, preprocessing, embedding, Elasticsearch Bulk writes and refresh) thread-safely; `EmbeddingStoreIngestorUtils.ingest` emits one summary log line at the end with `jobId/documentId/ingestVersion` and all timing counters.
- `EmbeddingStoreIngestorUtils.ingest()` reads the source file. The default path selects an extension parser (PDFBox/POI/Tika or text), then uses `PrioritySeparatorDocumentSplitter`, `TextCleaner`, and `ChunkDeduplicator`. With MinerU enabled, PDF uses the selected self-hosted Tasks or official online provider and enters `ingestParsedDocument()` through `StructuralDocumentChunker`. Both paths use the shared embedding and Elasticsearch publishing pipeline. `IngestionRunContext` carries job/version, processing options, reporter, and metrics, with `legacy()` for non-job callers. The MySQL initialization script includes the columns for both MinerU providers. See the [MinerU guide](docs/mineru-deployment-zh.md) for profile settings and existing-index mappings.

### RAG trace + offline RAGAS evaluation
- `RagTraceContext` holds a thread-local `RagTraceCollector` that captures the routing decision, selected knowledge-base IDs, vector/BM25/fused hits, final chunk IDs, and rerank scores. `MainAiServiceImpl` asynchronously persists completed or failed online traces and synchronously persists structured evaluation traces.
- `RagEvaluationController` exposes the admin APIs under `/rag-evaluation`. A dataset contains cases, and `POST /cases/promote-trace` turns an online trace into a case draft. `POST /evaluate` evaluates one question inline. `POST /runs` creates a pending run with a model, dataset, and frozen prompt. `GET /runs/compare` compares two runs.
- The worker claims the run, fetches cases, calls `POST /rag-evaluation/worker/evaluate` for each case, publishes results, then completes or fails the run. The backend checks each evaluation against the run's frozen prompt. It records the effective retrieval configuration and knowledge-base catalog at creation and refreshes the snapshot at claim. Online and structured evaluation share the knowledge-base augmentor. The Python worker computes deterministic metrics, including knowledge-base selection when cases supply expected IDs, and optional RAGAS judge metrics.
- `backend/src/main/resources/sql/init.sql` includes all RAG evaluation and trace tables. Import `rag-evaluation-seed.sql` afterward for optional examples.

### Realtime statistics
- `WebSocketConfig` registers a raw `/ws` handler (`ChatHandler`); `WebSocketSessionManger` tracks sessions, `WebSocketTask.sendStatistics()` broadcasts dashboard stats (`@Scheduled` cron currently commented out).

### Backend package conventions
- Layering: `controller` → `service` (`IXxxService` + `impl/XxxServiceImpl`) → `mapper` (MyBatis-Plus, XML in `resources/mapper/`). `dto`/`vo`/`entity` kept separate; responses wrapped in `Result<T>` / `PageResult<T>`. AI code under `ai/` (`config`, `service`, `tools`, `utils`).

## Gotchas
- Use the tracked `backend/src/main/resources/application.yaml.example` as the reference. `application.yaml` is local and Git-ignored. The template reads default chat and embedding settings from `DEFAULT_LLM_*` and `EMBEDDING_*`, and the optional Cohere key from `COHERE_API_KEY`. MySQL, Redis, Elasticsearch, and worker token settings also have environment overrides. Keep values private. `RagConfiguration` still contains an inline SearchApi credential.
- Template defaults for the DashScope OpenAI-compatible endpoint are `qwen-plus` for chat and `text-embedding-v4` for embedding.
- Elasticsearch index settings are under `rag.elasticsearch.*`. The default index is `smartticket-rag-chunks-v2`. Set `vector-dimensions` to match the embedding model output.
- Set `UPLOAD_TEMP_DIR` to a writable directory visible to both the upload handler and ingestion workers. The template's multipart directory is Windows-specific. MinerU parsing artifacts default to its `parsing-artifacts` subdirectory and can be moved with `MINERU_ARTIFACT_ROOT`.
- Import `backend/src/main/resources/sql/init.sql` into an empty MySQL database using the [README setup notes](README.md#4-初始化数据库). It creates the full schema and seeds one enabled system prompt. See the [hybrid retrieval setup guide](docs/rag-hybrid-retrieval-deployment.md) for the Elasticsearch index and re-ingestion.
- Keep the streaming chat `Authorization` header in sync with the token source in `userStore`.
