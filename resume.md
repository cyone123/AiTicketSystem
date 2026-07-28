**企业智能工单问答系统**

https://github.com/cyone123/AiTicketSystem

面向企业内部服务场景，设计并实现一套“智能问答 + 知识库检索 + 工单流转 + RAG 评估”的一体化系统。用户可通过 AI 助手基于企业知识库进行问答，AI 无法解决时可转入工单流程；管理员可管理知识库、模型、Prompt、会话、工单、RAG Trace 与评估数据集，形成从知识沉淀、智能应答到人工处理和效果评估的完整闭环。

**技术栈**：`Java 21`、`Spring Boot 3.5`、`LangChain4j`、`Reactor`、`MyBatis-Plus`、`MySQL`、`Redis`、`PgVector`、`Elasticsearch`、`MinIO`、`Resilience4j`、`Vue 3`、`Element Plus`、`RAGAS`

- 基于 Reactor `Flux` 实现大模型流式响应，使用 Redis 保存窗口化会话上下文；通过独立**线程池异步持久化**消息、Token 用量和调用日志，降低附属操作对响应链路的影响。
- 将工单流转抽象为**有限状态机**，统一创建、分派、转派、回复、关闭、取消等状态迁移，加入**权限校验**、乐观锁**并发控制**和状态历史记录，提升业务流程一致性和可维护性。
- 针对纯向量检索关键词召回不足、纯 BM25 语义理解能力弱的问题，设计 **Hybrid RAG** 检索架构，融合 PgVector 向量检索与 Elasticsearch BM25，并通过 **RRF 融合排序**和可选 ReRank 优化最终召回质量。
- 构建**异步文档索引管线**，支持 PDF、Word、Markdown 等多格式解析，完成文本清洗、分类型切片、中文分隔符优化、质量过滤与元数据抽取，通过**异步线程池与批处理**，提升大批量文档导入效率。
- 针对多模型接入和模型切换成本高的问题，设计**模型工厂与热加载机制**，支持 OpenAI-compatible 模型运行期新增、启停、删除，无需重启服务。
- 针对第三方模型 API 超时、限流和不稳定问题，引入 `Resilience4j`实现按模型维度的**重试、熔断和模型降级**，并对流式输出异常做幂等保护，避免重试导致重复响应。
- 构建 **RAG Trace 可观测体系**，记录路由决策、向量/BM25 命中、融合排序、最终上下文、Token 消耗、响应耗时和降级路径，为 Prompt 调优、检索优化和问题排查提供依据。
- 搭建旁路 Python Worker **离线评估体系**，支持任务领取、结果回传、阈值判定及基线对比，覆盖 Recall@K、MRR、NDCG、Faithfulness、Answer Correctness 等指标，实现 RAG 效果的可量化回归验证。