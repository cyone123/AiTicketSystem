# 可复现基准测试环境

本目录用于存放后续压测脚本、原始结果和汇总报告。第一阶段先提供可控模型与隔离配置，
当前不包含任何“已测”数字。

已新增可复现的 50 条企业制度与 IT 服务黄金集，包含独立语料、逻辑证据标注、离线校验和
幂等导入工具，见 [golden-dataset-v1/README.md](./golden-dataset-v1/README.md)。

## 1. 隔离边界

启动 `benchmark` profile 后：

- 默认流式 Chat、QueryRouter/查询压缩 Chat、Embedding 均使用本地 Mock，不访问第三方模型 API。
- MySQL 默认使用 `ai_ticket_benchmark` 数据库。
- Redis 默认使用 DB 15。
- PgVector 默认写入 `handbook_benchmark` 表。
- Elasticsearch 默认关闭；启用时使用 `smartticket-rag-chunks-benchmark` 索引。
- 检索策略默认 `VECTOR_ONLY`，必须显式设置环境变量才能切换实验组。

这些资源名称仍可通过环境变量覆盖，但不得指向生产库或生产索引。

## 2. 启动

先创建独立 MySQL 数据库并应用项目 SQL，再从 `backend/` 启动：

```powershell
$env:SPRING_PROFILES_ACTIVE = "benchmark"
mvn spring-boot:run
```

建议显式提供以下环境变量：

```powershell
$env:BENCHMARK_MYSQL_URL = "jdbc:mysql://localhost:3306/ai_ticket_benchmark"
$env:BENCHMARK_MYSQL_USERNAME = "root"
$env:BENCHMARK_MYSQL_PASSWORD = "<benchmark-only-password>"
$env:BENCHMARK_PGVECTOR_TABLE = "handbook_benchmark"
$env:BENCHMARK_REDIS_DATABASE = "15"
```

## 3. Mock 参数

| 环境变量 | 默认值 | 含义 |
|---|---:|---|
| `BENCHMARK_FIRST_TOKEN_DELAY_MS` | 80 | 首 token 前等待时间 |
| `BENCHMARK_TOKEN_INTERVAL_MS` | 20 | token 间隔 |
| `BENCHMARK_TOKEN_COUNT` | 32 | 每次输出 token 数 |
| `BENCHMARK_FAILURE_RATE` | 0 | 请求失败比例，范围 0~1 |
| `BENCHMARK_FAIL_AFTER_TOKENS` | 0 | 0=首 token 前失败，正数=输出后失败 |
| `BENCHMARK_EMBEDDING_DELAY_MS` | 25 | 每批 embedding 固定等待时间 |
| `BENCHMARK_EMBEDDING_DIMENSION` | 1024 | Mock 向量维度，须与 PgVector 表一致 |
| `BENCHMARK_SEED` | 20260728 | 确定性失败采样和向量生成种子 |
| `BENCHMARK_RETRIEVAL_STRATEGY` | VECTOR_ONLY | 检索实验组 |
| `BENCHMARK_ROUTE_ANSWER` | LOCAL_KB | Router 固定输出的业务路由 |
| `BENCHMARK_ROUTE_KNOWLEDGE_BASE_IDS` | 空 | LOCAL_KB 固定选择的知识库 ID，逗号分隔；为空时选目录首个 ID |

检索策略取值：`VECTOR_ONLY`、`BM25_ONLY`、`HYBRID_RRF`、`HYBRID_RERANK`。
选择含 BM25 的策略时还必须启用独立 Elasticsearch；选择 `HYBRID_RERANK` 时必须在非 Mock
质量实验中提供有效 ReRank 配置。

Router 路由取值：`LOCAL_KB`、`TICKET_ESCALATION`、`NO_ANSWER`。技术故障会记录为
`ROUTER_ERROR`；它只表示实际执行失败，不能作为数据集的期望路由，并且对应评估样例必定失败。

## 4. 指标口径

- 服务端 `ttftMs`：请求进入主对话到首 token 产生。
- 服务端 `modelTtftMs`：最终成功模型尝试到首 token 产生。
- 客户端 TTFT：发出请求到收到首个非哨兵 chunk。
- 客户端 stream-close：发出请求到 SSE 流关闭；用于覆盖完成回调和异步任务派发尾延迟。
- 索引吞吐：总 chunk 数除以批次提交到最后任务完成的墙钟时间。

并发 embedding 的 `embeddingDurationMs` 是各批次工作耗时累加值，不能作为墙钟吞吐分母。
