# AiTicketSystem 企业级落地技术评估报告

评估日期：2026-07-04

## 1. 评估结论

AiTicketSystem 已经不是简单的 CRUD Demo。项目在 AI + RAG + 工单闭环上有较完整的业务骨架，并且已经引入了工单状态机、RAG Trace、离线评估、模型热加载、模型调用重试/熔断/降级、文档预处理与混合检索等能力。这些设计说明项目已经具备“产品原型”和“技术验证平台”的基础。

但距离真正可落地的企业级项目，还存在明显差距。当前最大问题不在单个功能是否能跑通，而在生产级工程能力不足：认证授权不完善、数据库迁移和约束体系薄弱、部署与可观测体系缺失、关键链路缺少限流/幂等/异步化、配置和密钥治理不成熟、前端安全与接口安全边界不够清晰。

综合判断：

| 维度 | 当前成熟度 | 结论 |
| --- | --- | --- |
| 业务闭环 | 中高 | AI 问答、知识库、工单、评估链路已形成闭环 |
| 架构分层 | 中 | 后端分层清晰，但领域边界、任务异步化、平台能力仍不足 |
| 数据库设计 | 中低 | 有局部状态机表设计，但缺少统一基线 Schema、迁移工具、约束和索引治理 |
| 高并发能力 | 中低 | 有模型熔断，但缺少限流、队列、幂等、会话并发控制和背压策略 |
| 高性能能力 | 中 | RAG 检索已做混合召回，但业务查询、流式接口、评估查询仍有优化空间 |
| 高可用能力 | 低 | 缺少 Actuator、健康检查、容器化、灰度发布、自动恢复和灾备设计 |
| 安全合规 | 低 | 密码、JWT、RBAC、XSS、密钥、文件上传等需要优先整改 |
| 工程化 | 中低 | 有测试，但缺少 CI/CD、质量门禁、安全扫描、环境标准化 |
| AI 治理 | 中 | RAG 评估是亮点，但仍缺少线上质量门禁、内容安全、成本治理和 Prompt 版本治理 |

建议定位为：当前适合作为“企业智能工单 + RAG 系统的增强型原型”，若进入真实企业内网或生产环境，至少需要先完成 P0/P1 项。

## 2. 已有优势

### 2.1 业务主链路完整

系统覆盖用户端 AI 问答、知识库文档上传与入库、工单创建与处理、管理员模型/Prompt/会话/评估管理。相比普通单点功能项目，它已经形成“知识沉淀 -> RAG 问答 -> 人工工单兜底 -> 评估改进”的业务闭环。

### 2.2 工单状态机设计有企业化意识

`TicketWorkflowService` 将创建、分派、转派、回复、关闭、取消集中处理，并引入状态历史表与乐观锁版本字段。这比控制器直接改 `ticket.status` 更可靠，也为审计和并发冲突处理打下了基础。

### 2.3 AI/RAG 链路有较强技术深度

项目实现了 PgVector 向量检索、Elasticsearch BM25、RRF 融合、可选 ReRanker、Query Router、RAG Trace 和离线 RAGAS 评估 worker。这个方向是项目的亮点，技术完整性明显高于普通知识库问答样例。

### 2.4 模型调用具备初步韧性

`ResilienceConfiguration` 和 `ResilientChatExecutor` 已经按 `modelId` 做重试和熔断，`MainAiServiceImpl` 也支持主模型失败后降级到默认模型。这是生产化 AI 应用非常重要的基础。

### 2.5 测试已有关键覆盖

后端已有工单状态机、RAG 聚合、文档预处理、Trace、Elasticsearch 映射等测试；Python worker 也有指标与客户端测试。虽然还不够完整，但不是零测试状态。

## 3. 主要差距与改进建议

### 3.1 数据库设计与迁移体系

现状观察：

- SQL 脚本主要是功能增量脚本，例如 `ticket-state-machine.sql`、`rag-evaluation-system.sql`，缺少完整的数据库初始化基线。
- 未引入 Flyway 或 Liquibase，数据库变更依赖人工执行脚本。
- 多数业务关系依赖应用层约束，SQL 中外键、唯一约束、检查约束、软删除策略不完整。
- 一些 JSON 数据以 `text` 存储，例如评估指标、chunk id、配置快照，后续查询、统计和兼容性治理会比较困难。
- `ticket` 查询使用 `select *`、`like '%keyword%'`，没有看到针对高频查询的组合索引设计说明。
- PgVector、Elasticsearch、MySQL 之间缺少跨存储一致性补偿设计。

企业级差距：

- 没有可重复、可回滚、可审计的数据库变更流程。
- 缺少生产数据规模下的索引设计、执行计划验证和慢查询治理。
- 缺少数据生命周期管理，例如 Trace、会话、日志、上传文档、评估结果的归档与清理策略。
- 缺少数据字典和核心表 ER 说明，后续团队协作和运维排障成本会高。

建议：

1. 引入 Flyway 或 Liquibase，建立 `V1__baseline.sql` 和后续版本化迁移脚本。
2. 为核心表补充明确约束：用户唯一名、工单状态合法值、工单历史关联、会话归属、模型唯一 `model_id` 等。
3. 为高频查询增加组合索引：`ticket(user_id, status, update_time)`、`ticket(assignee_id, status, update_time)`、`session(user_id, update_time)`、`model_call_log(user_id, session_id, last_conversation_time)` 等。
4. 将需要查询分析的 JSON 字段拆为结构化列，或至少使用数据库原生 JSON 类型并建立生成列/索引。
5. 设计跨存储一致性策略：文档上传、向量入库、BM25 索引、文档状态更新需要具备失败补偿和可重试任务记录。

### 3.2 高并发与流量治理

现状观察：

- AI 流式接口直接由 `/chat` 和 `/chat/webSearch` 承载，接口参数通过 GET query 传输。
- 模型调用有重试/熔断，但入口层没有用户级、IP 级、模型级、会话级限流。
- Redis 会话记忆通过整段 JSON 读写，多个请求同时写同一个 `memoryId` 时可能发生上下文覆盖或顺序错乱。
- 文档 ingest 是同步入口，解析、清洗、embedding、向量库写入、ES 索引在同一链路中执行。
- `AiMessageAspect` 内部方法标注了 `@Async`，但同类内部调用通常不会经过 Spring 代理，异步可能没有真正生效。
- token 统计、反馈预创建、模型日志写入和聊天完成强绑定，缺少失败重试和死信机制。

企业级差距：

- 缺少限流、排队、超时、取消、熔断状态可视化。
- 缺少对长连接/流式响应的连接数上限和背压策略。
- 同一用户多会话、多端并发下，聊天记忆顺序和消息索引可能不稳定。
- 缺少任务队列支撑长耗时操作，峰值流量会直接打到应用、模型服务、向量库和 ES。

建议：

1. 将聊天接口改为 POST，使用 request body 传 `message/session/model`，避免长 query、特殊字符编码和日志泄露问题。
2. 引入 Resilience4j RateLimiter 或 Redis Lua 限流，按用户、模型、会话、IP 做分层配额。
3. 对同一 `memoryId` 建立会话级串行化机制：Redis 分布式锁、消息序号 CAS，或将会话消息改为 append-only 列表。
4. 文档入库改为异步任务：上传只落文件和 `UPLOADED` 状态，后台 worker 消费任务并更新 `PROCESSING/READY/FAILED`。
5. 引入任务表或消息队列，处理文档入库、RAG 评测、日志落库、反馈预创建等非实时操作。
6. 对流式接口增加超时、客户端断开检测、最大并发连接数、模型调用预算和取消机制。

### 3.3 高性能设计

现状观察：

- 工单查询存在 `like '%keyword%'`，数据量上来后会拖慢查询。
- 管理端会话分页中逐条计算反馈率，存在 N+1 查询风险。
- RAG 链路每次本地问答会经过 LLM Query Router 和 Query Compressor，本身成本较高。
- 文档解析和 embedding 过程同步执行，且缺少批处理吞吐、重试和并发度配置。
- 前端流式读取没有检查 `response.ok`，异常响应也可能被当作流处理。
- 前端聊天消息使用 `v-html` 渲染，安全风险之外也会影响后续富文本渲染策略。

企业级差距：

- 缺少性能基准：QPS、P95/P99 延迟、单文档入库耗时、向量召回耗时、模型首 token 延迟等。
- 缺少查询执行计划与慢查询分析。
- 缺少缓存策略，例如模型列表、当前系统 Prompt、会话摘要、热门知识问答。
- 缺少批量查询和聚合预计算。

建议：

1. 建立性能基线：普通 REST、流式首 token、完整回答耗时、文档入库吞吐、RAG 召回耗时。
2. 管理端统计和反馈率改为聚合 SQL 或预计算表。
3. 工单全文搜索改用 MySQL FULLTEXT、Elasticsearch，或至少限制 keyword 搜索范围并加分页上限。
4. 缓存低频变更配置：启用 Prompt、可用模型列表、模型详情、系统参数。
5. RAG 路由增加轻量规则/分类缓存，避免每次都用 LLM 判断简单问题。
6. 对 embedding 和 ES 写入做批量化、并发度、失败重试和断点恢复。

### 3.4 高可用与部署运维

现状观察：

- 项目未看到 Dockerfile、docker-compose、Kubernetes manifests 或部署脚本。
- 未引入 Spring Boot Actuator，缺少 `/health`、`/metrics` 等生产探针。
- 配置主要依赖单个 YAML example，缺少 dev/test/prod profile 分层。
- 没有 DB、Redis、PgVector、ES、MinIO 的连接池/超时/重试/健康依赖策略说明。
- WebSocket 定时推送统计任务处于注释状态。
- Trace 清理有 mapper，但没有看到稳定启用的调度任务。

企业级差距：

- 缺少可标准化部署环境。
- 缺少实例健康检查、优雅停机、滚动发布、故障恢复设计。
- 缺少基础设施依赖不可用时的降级策略。
- 缺少备份、恢复、数据保留和容量规划。

建议：

1. 增加 Dockerfile 和 docker-compose，用于本地一键启动 MySQL、Redis、Postgres+PgVector、MinIO、ES、后端、前端、worker。
2. 引入 Actuator + Micrometer，暴露健康检查、JVM、HTTP、DB、Redis、模型调用、RAG 检索指标。
3. 建立 `application-dev.yaml`、`application-test.yaml`、`application-prod.yaml`，生产配置只从环境变量或密钥系统读取。
4. 明确依赖健康策略：ES 不可用可降级，MySQL/Redis/PgVector/MinIO 不可用时应快速失败并告警。
5. 后端支持优雅停机：停止接收新流式请求，等待已开始的流式响应完成或超时。
6. 制定备份与恢复：MySQL binlog、Postgres 向量库、MinIO bucket、ES 可重建索引策略。

### 3.5 安全、认证与权限

现状观察：

- 用户密码明文保存，登录时直接字符串比较。
- JWT 签名 key 在应用启动时随机生成，重启后旧 token 全部失效；同时 token 过期时间写法存在明显风险，可能远超预期。
- 没有 Spring Security，权限主要靠拦截器和业务方法手写判断。
- `SessionController` 多个接口信任前端传入 `userId`，存在越权读取/删除他人会话的风险。
- 聊天接口由前端拼接 `memoryId=userId:sessionId`，后端未强校验 `memoryId` 中 userId 是否等于当前登录用户。
- 一些状态变更使用 GET，例如删除文档、删除会话、取消/关闭工单兼容接口。
- 前端 `AiAsk.vue` 使用 `v-html` 渲染模型输出，若模型输出或历史消息包含恶意 HTML，存在 XSS 风险。
- `RagConfiguration` 中存在硬编码外部服务 API Key，`rag_eval_worker/rag_eval_worker/.env` 当前被 git 跟踪，密钥治理风险较高。
- 文件上传缺少白名单、病毒扫描、内容类型校验和危险文件处理策略。

企业级差距：

- 缺少密码哈希、登录风控、账号锁定、刷新 token、token 吊销。
- 缺少统一 RBAC/ABAC 权限模型。
- 缺少接口级鉴权注解和安全测试。
- 缺少密钥扫描、密钥轮换和最小权限凭证。
- 缺少 XSS、CSRF、文件上传安全、审计日志等基础安全治理。

建议：

1. 引入 Spring Security，统一认证、授权、异常返回和方法级权限控制。
2. 密码使用 BCrypt/Argon2 哈希，注册和登录增加强度校验、失败次数限制。
3. JWT key 从环境变量/密钥系统加载，设置合理过期时间、issuer、audience，并支持刷新和吊销。
4. 后端所有用户资源操作都从 `BaseContext` 取当前用户，不接受前端传入 userId 作为授权依据。
5. 移除或限制 GET 状态变更接口，统一改为 POST/PUT/DELETE，并加入幂等键或二次确认。
6. 前端禁用裸 `v-html`，使用安全 Markdown 渲染器和 HTML sanitize。
7. 移除代码中的硬编码密钥，轮换已泄漏密钥，将 `.env` 从版本控制中移除并补充 `.env.example`。
8. 文件上传增加扩展名白名单、MIME 嗅探、大小/页数限制、杀毒扫描、隔离区和解析沙箱。

### 3.6 可观测性与故障定位

现状观察：

- RAG Trace 做得较好，能记录召回、融合、最终 chunk、token、延迟等。
- 业务系统整体缺少统一 requestId、traceId、结构化日志、错误码和指标。
- 异常返回大多是 `Result.error(message)`，HTTP 状态码和业务错误码没有形成体系。
- 模型熔断状态、重试次数、降级次数没有暴露到管理端或 Prometheus。
- 前端没有错误采集、性能监控和用户行为日志。

企业级差距：

- 线上问题难以跨前端、后端、模型服务、Redis、DB、PgVector、ES、MinIO 串起来定位。
- 缺少 SLO/SLI，例如问答成功率、首 token 延迟、RAG 命中率、工单处理耗时、worker 成功率。
- 缺少告警策略。

建议：

1. 引入统一 requestId，在网关/拦截器生成并贯穿日志、Trace、响应头。
2. 使用结构化日志，避免 `System.out.println`，敏感字段脱敏。
3. 引入 Micrometer + Prometheus + Grafana，监控 HTTP、JVM、DB、Redis、AI 调用、RAG 检索、worker。
4. 建立错误码体系：认证、权限、参数、业务冲突、外部依赖、系统异常分层。
5. 管理端展示模型健康度、熔断状态、降级次数、平均 token、平均延迟。
6. 前端加入异常上报和接口性能埋点。

### 3.7 工程化与质量保障

现状观察：

- 后端没有 Maven Wrapper，依赖本地 Maven。
- 未看到 CI/CD 工作流。
- 未看到 JaCoCo、Checkstyle、SpotBugs、PMD、Sonar、依赖漏洞扫描、密钥扫描。
- 前端有 ESLint，但没有单元测试、组件测试、E2E 测试。
- 后端测试主要集中在部分核心模块，控制器、鉴权、数据库集成、并发冲突、端到端链路仍不足。
- Python worker 有测试，但缺少持续运行模式、任务心跳、超时接管、死信和并发 worker 设计。

企业级差距：

- 缺少从提交到部署的自动化质量门禁。
- 缺少跨服务集成测试环境。
- 缺少版本发布、回滚、变更记录和制品管理。

建议：

1. 增加 Maven Wrapper，锁定构建环境。
2. 建立 CI：后端测试、前端 lint/build、worker pytest、依赖漏洞扫描、密钥扫描。
3. 引入 JaCoCo 覆盖率门禁，至少覆盖核心服务、权限、工单状态机、RAG 评估、文档入库。
4. 使用 Testcontainers 做 MySQL、Redis、Postgres/PgVector、ES 的集成测试。
5. 前端补充 Vitest + Playwright/Cypress，覆盖登录、聊天、工单、知识库、RAG 评估关键路径。
6. 建立 release 流程：版本号、CHANGELOG、数据库迁移、回滚说明、制品归档。

### 3.8 AI/RAG 治理

现状观察：

- RAG 评估系统是明显亮点，已经支持数据集、case、run、result、worker 和可选 RAGAS。
- 线上 Trace 可以晋升为评估样例，有持续改进意识。
- 但 Prompt、模型配置、检索配置、评估阈值还没有形成完整发布门禁。
- 内容安全、敏感信息过滤、引用来源、答案置信度、无法回答策略仍不充分。
- Web 搜索与本地知识库结果没有统一可信度和引用治理。

企业级差距：

- 企业 AI 系统需要回答质量、成本、安全、合规可控，而不仅是能调用模型。
- 缺少 Prompt 版本管理和灰度发布。
- 缺少模型输出安全过滤、PII 脱敏、越权知识访问控制。
- 缺少 token 成本预算和租户/部门维度统计。

建议：

1. 将 Prompt、模型、检索参数纳入版本化发布，并保存每次线上调用的版本快照。
2. 将 RAG 评估接入 CI 或发布流程，低于阈值禁止上线。
3. 引入答案引用、来源展示、置信度和“无法确定”策略。
4. 对用户输入和模型输出做敏感信息检测、注入攻击检测和内容安全过滤。
5. 增加 token 预算、用户/部门/模型维度成本报表。
6. 将知识库文档增加权限标签，检索阶段按用户权限过滤 chunk。

## 4. 优先级路线图

### P0：生产前必须修复

1. 修复认证安全：密码哈希、JWT 固定密钥配置、合理过期时间、后端强校验资源归属。
2. 清理密钥风险：移除硬编码 API Key，轮换已泄漏凭证，停止跟踪 `.env`，补 `.env.example`。
3. 修复前端 XSS：替换裸 `v-html`，引入安全 Markdown 渲染和 sanitize。
4. 建立数据库迁移体系：引入 Flyway/Liquibase，提供完整 baseline schema。
5. 增加 Actuator 健康检查和基础指标。
6. 建立最小 CI：后端测试、前端 build/lint、worker pytest、密钥扫描。
7. 修复会话越权：所有 session/chat/ticket/document/admin 接口统一以后端当前用户和角色判断。
8. 状态变更接口语义改造：删除/关闭/取消等改为合适 HTTP 方法，并处理兼容接口下线计划。

### P1：企业内测前完成

1. 文档入库异步化，增加任务状态、失败重试、断点恢复。
2. 聊天入口限流、并发控制、超时和取消机制。
3. 关键查询索引优化和 N+1 查询治理。
4. 统一错误码、requestId、结构化日志。
5. Docker Compose 一键环境，覆盖 MySQL、Redis、PgVector、MinIO、ES。
6. 增加集成测试和端到端测试。
7. 管理端展示模型健康、熔断、降级、token 成本和 RAG 指标。

### P2：生产运行能力

1. Kubernetes/容器化部署，支持滚动发布、优雅停机、水平扩缩容。
2. Prometheus + Grafana + Alertmanager，建立 SLO 和告警。
3. 引入消息队列或任务调度平台，处理文档入库、评估、异步日志和补偿任务。
4. 建立备份恢复和灾备演练。
5. 数据生命周期管理：Trace、日志、会话、上传文件、评估结果归档和清理。
6. 完善 RBAC/ABAC，支持多部门、多角色、多知识库权限。

### P3：AI 治理增强

1. Prompt/模型/检索配置版本化和灰度发布。
2. RAG 评估质量门禁接入发布流程。
3. 知识库 chunk 级权限过滤。
4. 内容安全、PII 脱敏、Prompt Injection 防护。
5. 成本预算、限额和模型路由策略。

## 5. 建议目标架构

```mermaid
flowchart LR
    FE["Vue Admin/User UI"] --> GW["API Gateway / BFF"]
    GW --> AUTH["Auth & RBAC"]
    GW --> API["Spring Boot Business API"]
    GW --> CHAT["AI Chat API"]

    API --> MYSQL["MySQL: business data"]
    API --> REDIS["Redis: session/cache/rate limit"]
    API --> MINIO["MinIO: source files"]

    CHAT --> MEMORY["Chat Memory Service"]
    CHAT --> RAG["RAG Orchestrator"]
    CHAT --> MODEL["Model Gateway"]
    CHAT --> TRACE["Trace & Metrics"]

    RAG --> PGVECTOR["Postgres + PgVector"]
    RAG --> ES["Elasticsearch BM25"]
    MODEL --> LLM["OpenAI-compatible LLMs"]

    API --> MQ["Queue / Task Table"]
    MQ --> INGEST["Document Ingestion Worker"]
    MQ --> EVAL["RAG Eval Worker"]
    INGEST --> PGVECTOR
    INGEST --> ES
    INGEST --> MYSQL
    EVAL --> CHAT
    EVAL --> MYSQL

    API --> OBS["Actuator / Prometheus / Logs / Traces"]
    CHAT --> OBS
    INGEST --> OBS
    EVAL --> OBS
```

核心思想：

- 用户请求链路保持短、可控、可限流。
- 长耗时任务全部异步化。
- AI 模型调用通过 Model Gateway 统一治理超时、重试、熔断、成本和审计。
- RAG 召回、答案生成、Trace、评估形成闭环，但不阻塞核心业务链路。
- 生产观测、密钥、配置、数据库迁移成为平台基础能力，而不是散落在业务代码中。

## 6. 企业级验收清单

进入生产前建议至少满足：

| 类别 | 验收项 |
| --- | --- |
| 安全 | 密码哈希、JWT 密钥外置、RBAC、资源归属校验、XSS 修复、密钥扫描通过 |
| 数据 | Flyway/Liquibase 基线迁移、核心约束和索引、备份恢复脚本 |
| 并发 | 用户/模型/API 限流、会话并发控制、流式超时和取消 |
| 性能 | 有压测报告，定义 QPS、P95/P99、首 token 延迟、文档入库吞吐 |
| 高可用 | Actuator 健康检查、容器化部署、优雅停机、依赖降级策略 |
| 可观测 | requestId、结构化日志、Prometheus 指标、核心告警 |
| 工程化 | CI/CD、测试覆盖率门禁、依赖漏洞扫描、制品版本管理 |
| AI 治理 | RAG 评估门禁、Prompt/模型版本、输出安全、token 成本统计 |
| 运维 | 环境分层、配置模板、部署手册、回滚手册、数据清理任务 |

## 7. 总结

这个项目最有价值的部分是 AI/RAG 与工单业务的结合已经成型，而且在 RAG 评估、模型韧性和工单状态机上做出了不少“往企业级走”的设计。真正的短板集中在生产工程：安全、迁移、部署、观测、限流、异步任务和质量门禁。

如果目标是课程展示或原型验证，当前已经具备较强说服力；如果目标是真实企业落地，应优先完成 P0 安全与工程底座，再推进 P1 的异步化、限流、索引和可观测能力。完成 P0/P1 后，项目会从“功能完整的原型”提升到“可内测的企业系统”；完成 P2/P3 后，才更接近可长期生产运行的企业级平台。
