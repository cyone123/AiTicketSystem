# 企业智能工单问答系统

## 总体介绍

主导设计与开发企业级智能工单问答系统，面向企业内部员工知识咨询与工单流转场景，基于 Spring Boot、Vue 3、LangChain4j、Redis、PgVector、MinIO 构建 AI 问答、知识库 RAG、工单状态机、模型配置管理与后台运营能力。系统支持本地知识库问答、联网检索、流式响应、多模型热加载、对话记忆持久化和工单全流程处理，提升企业内部问题响应效率与工单处理规范性。

## 项目亮点

### 1. 基于 LangChain4j 的 RAG 问答链路：支撑企业知识库智能检索

- 设计并实现本地知识库问答链路，覆盖文档上传、MinIO 存储、PDF/Word/Excel 等文件解析、文本切片、Embedding 生成、PgVector 向量存储与相似度检索。
- 基于 `RetrievalAugmentor` 组织查询改写、知识库相关性路由、向量召回和上下文注入流程，降低无关问题对知识库检索链路的无效消耗。
- 提供本地知识库问答与联网搜索两套检索增强能力，分别面向企业私有知识和外部实时信息查询场景。
- 针对高频问答和多文档入库场景，梳理检索缓存、Embedding 缓存、批量向量化与异步索引 Pipeline 等性能优化方案，为后续扩展预留清晰演进路径。

### 2. 流式 AI 对话与对话记忆：提升交互体验与上下文连续性

- 基于 Reactor `Flux<String>` 封装 LangChain4j 流式回调，实现 AI 回复的实时增量输出，前端通过原生 `fetch` 和 `ReadableStream` 消费流式内容。
- 使用 Redis 持久化对话记忆，并通过 `MessageWindowChatMemory` 控制上下文窗口，支持按用户与会话维度恢复历史上下文。
- 设计流式完成后的异步持久化流程，自动保存 AI 回复、统计 token 消耗、记录模型调用日志并生成消息反馈记录，避免阻塞主问答链路。
- 对流式过程中已经输出 token 后的异常进行区分处理，避免失败重试导致用户侧重复收到内容。

### 3. 多模型动态管理与容错降级：支持模型热加载与稳定调用

- 设计模型配置管理能力，将模型类型、API 地址、密钥、模型名称等配置持久化到数据库，支持后台新增、更新、启停和删除模型。
- 基于 `AiModelFactory` 维护线程安全的模型实例缓存，支持 OpenAI 兼容协议下的 OpenAI、DeepSeek、Qwen 等模型接入，并在配置变更后完成模型热加载。
- 引入 Resilience4j，为不同 `modelId` 维护独立的重试与熔断策略，避免单个异常模型影响其他模型调用。
- 实现非默认模型失败后的自动降级逻辑，在重试耗尽或熔断打开时切换到默认模型，提高 AI 服务整体可用性。

### 4. 工单状态机与审计追踪：保障业务流转一致性

- 将工单创建、指派、改派、回复、关闭、取消等操作收敛到统一的 `TicketWorkflowService`，避免控制层和工具类直接修改工单状态。
- 通过 `TicketStatus` 与 `TicketAction` 明确定义状态与动作边界，每次状态变更写入 `ticket_status_history`，支持工单处理过程追踪与审计。
- 在工单表引入 `assignee_id`、`assigned_at`、`closed_at`、`cancelled_at`、`version` 等字段，完整记录当前处理状态与关键时间节点。
- 使用数据库乐观锁控制并发状态更新，状态变更冲突时提示用户刷新后重试，保证高并发场景下的状态一致性。

### 5. 前后端一体化管理后台：覆盖知识库、模型、工单与统计运营

- 后端基于 Spring Boot 3、MyBatis-Plus、JWT 拦截器和分层 DTO/VO 设计，实现用户认证、权限控制、工单管理、模型管理、文档管理与统计接口。
- 前端基于 Vue 3、Vite、Pinia、Vue Router 与 Element Plus 搭建员工端和管理员端，员工可进行 AI 问答与工单提交，管理员可处理工单、管理模型和维护知识库。
- 通过 axios 拦截器统一注入 JWT，并在 401 场景下清理登录状态和重定向登录页；管理员路由基于用户角色进行访问控制。
- 管理端工单页面支持认领、指派、改派、回复、关闭、取消等操作，员工端支持查看工单详情、回复时间线和取消未终态工单。

## 技术栈

- 后端：Spring Boot 3.5、Java 21、MyBatis-Plus、MySQL、Redis、PgVector、MinIO、LangChain4j、Resilience4j、Reactor
- 前端：Vue 3、Vite、Element Plus、Pinia、Vue Router、Axios、原生 Fetch Streaming
- AI/RAG：OpenAI 兼容协议、Qwen/DeepSeek/OpenAI、Embedding、向量检索、查询改写、检索增强生成、联网搜索
