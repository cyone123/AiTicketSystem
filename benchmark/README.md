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
| `BENCHMARK_DEFAULT_FAILURE_RATE` | 继承 `BENCHMARK_FAILURE_RATE` | 只控制 `default` 模型的失败比例 |
| `BENCHMARK_DEFAULT_FAIL_AFTER_TOKENS` | 继承 `BENCHMARK_FAIL_AFTER_TOKENS` | 只控制 `default` 的失败时点 |
| `BENCHMARK_DEFAULT_ADDITIONAL_DELAY_MS` | 0 | 只为 `default` 的首 token 前增加额外延迟 |
| `BENCHMARK_DEFAULT_HANG` | false | `default` 不回调完成/失败，用于验证调用超时 |
| `BENCHMARK_FAULT_MODEL_FAILURE_RATE` | 0 | 只控制 `fault-injection` 模型的失败比例 |
| `BENCHMARK_FAULT_MODEL_FAIL_AFTER_TOKENS` | 0 | 只控制 `fault-injection` 的失败时点 |
| `BENCHMARK_FAULT_MODEL_ADDITIONAL_DELAY_MS` | 0 | 只为 `fault-injection` 增加额外延迟 |
| `BENCHMARK_FAULT_MODEL_HANG` | false | `fault-injection` 不回调，用于验证调用超时 |
| `BENCHMARK_MODEL_STREAM_IDLE_TIMEOUT_MS` | 3000 | 首 token 前及相邻流分片之间的空闲超时；首 token 后超时禁止重试/降级 |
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

### 运行期故障切换

`default` 与每个数据库 `type=mock` 的模型都按 `modelId` 保存独立策略、seed 和请求序列。
启动配置里显式提供了 `default` 与 `fault-injection` 两组互不影响的参数；其他 Mock 模型可在
`benchmark.mock.models.<modelId>` 下添加覆盖项。更新策略不会重建模型或熔断器，因此适合连续执行
`CLOSED → OPEN → HALF_OPEN → CLOSED` 恢复实验。

除内置 `default` 外，配置策略不会自动注册模型；使用 `fault-injection` 前须在 benchmark 数据库的
模型管理中创建并启用 `modelId=fault-injection, type=mock`，确认模型工厂已经热加载。

控制接口只在 `benchmark` profile 且 `benchmark.mock.enabled=true` 时注册，并要求已登录管理员 JWT；
它只返回 Mock 行为参数，不返回 API key、数据库密码等秘密：

- `GET /benchmark/mock-models/{modelId}`：读取当前策略和该模型自己的请求序号。
- `PATCH /benchmark/mock-models/{modelId}`：局部更新策略。`mode` 可取 `HEALTHY`、`FAILURE`、`HANG`。
- `POST /benchmark/mock-models/{modelId}/reset`：恢复 profile 基线并把该模型请求序号归零。

例如，将主 Mock 置为首 token 前必定失败，再恢复健康；两次更新之间 breaker 状态会保留：

```http
PATCH /benchmark/mock-models/fault-injection
Authorization: Bearer <admin-jwt>
Content-Type: application/json

{"mode":"FAILURE","failureRate":1.0,"failAfterTokens":0}
```

```http
PATCH /benchmark/mock-models/fault-injection
Authorization: Bearer <admin-jwt>
Content-Type: application/json

{"mode":"HEALTHY"}
```

`failAfterTokens=0` 表示首 token 前失败，正数 `N` 表示第 N 个 token 输出后失败；若 `N` 大于
`tokenCount`，本次输出正常结束。`additionalDelayMs` 叠加在基础首 token 延迟上。`HANG` 模式故意
不触发模型回调，必须由外层模型调用 timeout 收敛。策略更新默认保留请求序号；仅在需要重放确定性
采样序列时传 `resetSequence=true`，或调用 reset。

### 弹性状态与实验指标

模型调用按 `modelId` 维护 Retry/CircuitBreaker，并额外聚合逻辑执行、超时、快速拒绝、降级和
状态迁移计数。以下接口同样只在 `benchmark` profile 暴露并要求管理员 JWT：

- `GET /benchmark/resilience/models`：读取所有已参与调用的模型指标；
- `GET /benchmark/resilience/models/{modelId}`：读取单模型的 breaker 状态、失败率和事件计数；
- `POST /benchmark/resilience/models/{modelId}/reset`：重置该模型的 breaker 与实验计数。

Mock policy reset 与 resilience reset 职责不同：前者恢复故障参数和确定性请求序列，后者清理
熔断器窗口及观测计数。开始新实验轮次时应同时 reset；验证 `OPEN → HALF_OPEN → CLOSED` 的同一
轮故障恢复时则不能重置 resilience 状态，只把 Mock policy 从 `FAILURE/HANG` 切回 `HEALTHY`。

空闲 timeout 发生在首 token 前时会进入重试；一旦已经向客户端输出内容，timeout 会转成
`StreamAlreadyStartedException`，不再重试或降级，避免重复输出。

## 4. 指标口径

- 服务端 `ttftMs`：请求进入主对话到首 token 产生。
- 服务端 `modelTtftMs`：最终成功模型尝试到首 token 产生。
- 客户端 TTFT：发出请求到收到首个非哨兵 chunk。
- 客户端 stream-close：发出请求到 SSE 流关闭；用于覆盖完成回调和异步任务派发尾延迟。
- 索引吞吐：总 chunk 数除以批次提交到最后任务完成的墙钟时间。

并发 embedding 的 `embeddingDurationMs` 是各批次工作耗时累加值，不能作为墙钟吞吐分母。
