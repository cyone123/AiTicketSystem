# AGENTS.md

This file provides guidance to codex when working with code in this repository.

## Project Overview

AiTicketSystem is an enterprise smart ticket + knowledge-base Q&A system (企业智能工单问答系统). Customers chat with an AI assistant backed by RAG over a company knowledge base, optionally search the web. If AI could not reslove customer's problom, ai will help create a ticket. Admins manage tickets, models, prompts, documents, sessions, and statistics.

The repo is split into two independent projects with their own git history and tooling:
- `backend/` — Spring Boot 3.5.6 / Java 21, LangChain4j for AI/RAG, MyBatis-Plus + MySQL, Redis, PgVector, MinIO.
- `frontend/` — Vue 3 + Vite + Element Plus + Pinia + Vue Router.

## Commands

### Backend (run from `backend/`)
There is no Maven wrapper; use a locally installed `mvn`.
```sh
mvn spring-boot:run          # run the app (port 8080)
mvn clean package            # build jar
mvn test                     # run tests, including TicketWorkflowServiceTest
mvn test -Dtest=TicketWorkflowServiceTest#method  # run a single workflow test method
```
API docs (knife4j/OpenAPI) are served once running; only `com.smartticket.controller` under `/api/**` is scanned.

### Frontend (run from `frontend/`)
```sh
npm install
npm run dev      # Vite dev server; proxies /api -> http://localhost:8080 (strips /api prefix)
npm run build
npm run lint     # eslint --fix --cache
```

## Architecture

### Request/auth flow
- All backend endpoints require a JWT in the `Authorization` header except `/user/login` and `/user/register` (see `WebMvcConfig` + `JwtTokenInterceptor`).
- The interceptor parses the token and stashes `userId` in `BaseContext` (a ThreadLocal) for the request.
- Frontend attaches the token via the axios interceptor in `src/utils/http.js`; a 401 clears the user store and redirects to `/login`.
- Routes: `/` is the user chat layout, `/admin/*` is the admin dashboard (guarded by `role === 'admin'` in `router/index.js`), `/login`.

### Ticket workflow/state machine
- The ticket lifecycle is now guarded by `TicketWorkflowService`; do **not** update `ticket.status` directly from controllers, reply services, AI tools, or ad-hoc mapper calls. All create/assign/reassign/reply/resolve/cancel flows must go through this service so validation, optimistic locking, and history writes stay consistent.
- Status values are defined by `TicketStatus`: `NEW=1` (待受理), `ASSIGNED=2` (已分派), `IN_PROGRESS=3` (处理中), `CLOSED=4` (已关闭), `CANCELLED=5` (已取消). `TicketConstant` keeps compatibility aliases, but new code should prefer `TicketStatus`.
- Actions are defined by `TicketAction`: `CREATE`, `ASSIGN`, `REASSIGN`, `REPLY`, `RESOLVE`, `CANCEL`. Every successful action writes a `ticket_status_history` row.
- `ticket` now stores current workflow state: `assignee_id`, `assigned_at`, `update_time`, `closed_at`, `cancelled_at`, and `version`. The `version` field is used for optimistic locking; update failures should surface as “工单状态已变化，请刷新后重试”.
- `ticket_reply` is append-only for ticket handling. Do not reintroduce “one ticket overwrites one reply”; detail APIs return `replies` and `statusHistories` for timeline rendering.
- New action endpoints live under `/ticket/{ticketId}/...`: `assign`, `reassign`, `reply`, `resolve`, `cancel`. Legacy `GET /ticket/resolve` and `GET /ticket/cancel` are only compatibility shims and still delegate to `TicketWorkflowService`.
- Creation no longer trusts frontend `userId`; use `BaseContext.getCurrentId()`. Admin-only actions validate the current user’s role by loading `User`. Employees can only cancel and view their own tickets.
- Before running the workflow code against an existing database, apply `backend/src/main/resources/sql/ticket-state-machine.sql` to add workflow columns and `ticket_status_history`, and to migrate old `3/4` status values to `CLOSED/CANCELLED`.
- Frontend ticket APIs are in `frontend/src/apis/ticket.js`. Admin UI (`Dashboard/components/TicketManagement.vue`) shows claim/assign/reassign/reply/close/cancel actions by status; employee UI (`views/Ticket/index.vue`) shows read-only terminal tickets and allows cancel only for non-terminal tickets.

### AI chat + RAG (the core of the system)
The chat pipeline lives in `backend/.../ai/`:
- `AiChatController` exposes `GET /chat` (local knowledge base) and `GET /chat/webSearch` (web search), both returning a streaming `Flux<String>`.
- `MainAiServiceImpl.chat()` orchestrates each turn: load chat memory → build augmentation request → run the `RetrievalAugmentor` → stream tokens. It is a **stateless** `@Component`: the controller passes `modelId` and the `RetrievalAugmentor` as method args (do NOT reintroduce shared mutable setter state — it caused cross-request races under concurrency).
- `AiModelFactory` holds a `ConcurrentHashMap<modelId, StreamingChatModel>` (thread-safe: chat threads read while the admin thread writes). It seeds a `"default"` model (constant `AiModelFactory.DEFAULT_MODEL_ID`) from `application.yaml`, then builds DB-configured models (`model_config`, status=1) at startup, skipping individual bad configs so one failure can't abort boot. `build()` supports OpenAI-compatible types (`openai`/`deepseek`/`qwen`) and throws on unknown type rather than caching a null.
- **Model hot-reload**: `ModelConfigServiceImpl` keeps the factory in sync on add/update/enable/delete — always **DB-first, then cache**, all `@Transactional(rollbackFor)` so a failed `addModel()` rolls back the row and cache stays consistent. New models are usable without a restart. `AiModelFactory.reload()` rebuilds the whole map from DB as an ops fallback.
- `RagConfiguration` defines two `RetrievalAugmentor` beans:
  - `retrievalAugmentor` — PgVector retriever + an LLM `QueryRouter` that first asks the model whether the question relates to the knowledge base (returns no retrievers if "否"/no), plus a `CompressingQueryTransformer`.
  - `webSearchRetrievalAugmentor` — SearchApi (bing) web search retriever.
  - Both share a `ContentInjector` whose prompt template injects retrieved context as the model's own knowledge. A Cohere re-ranking `ContentAggregator` exists but is commented out.
- `StreamingReactor.flex()` bridges LangChain4j's callback-based `StreamingChatModel` to a Reactor `Flux<String>`. On completion it emits a sentinel chunk `"__TOKEN_USAGE__<n>"`; this is filtered out of the user-visible stream and used for token accounting. The frontend (`AiAsk.vue`) reads the stream with the native `fetch` + `ReadableStream` API (not axios) and must also strip this marker. `onError` propagates via `sink.error` (a previous empty impl swallowed errors and hung the request); a `started` flag distinguishes errors that occur *after* tokens have been emitted — wrapped as `StreamAlreadyStartedException` so retry/fallback skip them (re-running would duplicate output).

### Resilience (model call fault tolerance)
- `ResilienceConfiguration` defines per-`modelId` Resilience4j `CircuitBreakerRegistry` + `RetryRegistry` (so one failing model doesn't trip others). Circuit breaker: count sliding window 10, opens at ≥50% failure rate, 30s open then auto half-open. Retry: max 3 attempts, exponential backoff (0.5s ×2), ignores `StreamAlreadyStartedException`.
- `ResilientChatExecutor.execute()` wraps the stream with **retry inner, circuit breaker outer** (the breaker observes the post-retry outcome, so transient blips don't count as failures).
- `MainAiServiceImpl.streamWithFallback()` adds `onErrorResume` **auto-degradation to the default model** when a non-default model exhausts retries / the breaker is open. No fallback when the request already targets `default`, or when the stream already started (`StreamAlreadyStartedException`).

### Chat memory & async persistence
- Conversation memory is persisted in Redis via `PersistentChatMemoryStore` (a `ChatMemoryStore`), wrapped in a `MessageWindowChatMemory` (max 100 messages) by `ChatMemoryConfiguration`.
- **`memoryId` format is `userId:sessionId`** — this convention is parsed by substring in several places (`AiMessageAspect`, feedback saving). Preserve it when touching chat code.
- `AiMessageAspect` runs `@AfterReturning` on `AiMessagePointcut.aiStreamDone(...)`: appends the AI message to memory, increments a Redis token counter (`tokenUsage:totalTokenCount`), writes a `ModelCallLog`, and pre-creates a `MessageFeedback` row. The DB writes run on the `aiMessagePersistExecutor` async pool (`AsyncConfig`).

### Document ingestion (knowledge base)
- Upload goes through `DocumentController` → MinIO storage; `EmbeddingStoreIngestorUtils.ingest()` loads the file, picks a parser by extension (PDFBox / POI / Tika), embeds it, and writes vectors to PgVector. Document `status` is updated to 2 after ingestion.

### Realtime statistics
- `WebSocketConfig` registers a raw `/ws` handler (`ChatHandler`); `WebSocketSessionManger` tracks sessions and `WebSocketTask.sendStatistics()` broadcasts dashboard stats (the `@Scheduled` cron is currently commented out).

### Backend package conventions
- Layering: `controller` → `service` (interface `IXxxService` + `impl/XxxServiceImpl`) → `mapper` (MyBatis-Plus, XML in `resources/mapper/`).
- `dto` (request) / `vo` (response) / `entity` (DB) are kept separate. REST responses are wrapped in `Result<T>` / `PageResult<T>`.
- AI-specific code is namespaced under the `ai/` subpackage (`config`, `service`, `tools`, `utils`).

## Gotchas
- `application.yaml` and `RagConfiguration` contain hardcoded API keys (DashScope/qwen, SearchApi, Cohere) and DB/Redis passwords. Treat these as real secrets — do not echo their values, and prefer externalizing them if asked to refactor config.
- The default LLM provider is Alibaba DashScope via its OpenAI-compatible endpoint (`qwen-max`, embeddings `text-embedding-v4`, dimension 1024). `AiModelFactory.build()` accepts `type` of `openai`/`deepseek`/`qwen` (all via the OpenAI-compatible client) and throws on anything else — add a new `switch` branch there to support a non-OpenAI-protocol provider.
- The multipart upload `location` and other paths in `application.yaml` are Windows-absolute (`D:\...`); adjust for the local environment.
- Frontend streaming chat bypasses the axios instance and calls `fetch` directly, so it sets the `Authorization` header manually — keep that in sync with the token source in `userStore`.
