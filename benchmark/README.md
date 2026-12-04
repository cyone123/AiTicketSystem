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
- Elasticsearch 默认使用独立索引 `smartticket-rag-chunks-v2-benchmark`，同时存储文本与向量。
- 检索策略默认 `VECTOR_ONLY`，必须显式设置环境变量才能切换实验组。

这些资源名称仍可通过环境变量覆盖，但不得指向生产库或生产索引。

## 2. 启动

先在独立的 MySQL 空库中导入 [init.sql](../backend/src/main/resources/sql/init.sql)，再从 `backend/` 启动：

```powershell
$env:SPRING_PROFILES_ACTIVE = "benchmark"
mvn spring-boot:run
```

建议显式提供以下环境变量：

```powershell
$env:BENCHMARK_MYSQL_URL = "jdbc:mysql://localhost:3306/ai_ticket_benchmark"
$env:BENCHMARK_MYSQL_USERNAME = "root"
$env:BENCHMARK_MYSQL_PASSWORD = "<benchmark-only-password>"
$env:BENCHMARK_ELASTICSEARCH_INDEX = "smartticket-rag-chunks-v2-benchmark"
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
| `BENCHMARK_EMBEDDING_DIMENSION` | 1024 | Mock 向量维度，同时用于创建 Elasticsearch 向量字段 |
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

## 5. Locust 场景

从仓库根目录安装依赖：

```powershell
python -m pip install -r benchmark/requirements-locust.txt
python -m pip install -r benchmark/tools/requirements.txt
```

目前提供四个可直接运行的场景：

- `chat_capacity.py`：登录、创建独立会话、完整消费 `/chat` 流，分别记录客户端 TTFT、响应头和 stream-close；
- `fault_injection.py`：运行前重置并切换指定 Mock 模型，结束时导出 Retry、timeout、fallback 和 CircuitBreaker 快照；
- `ticket_capacity.py`：创建、查询、分派、回复、关闭的混合容量流量；
- `ticket_hotspot.py`：多个用户争用少量工单，区分状态机 winner 与业务冲突；
- `step_shape.py`：可与任一场景组合，默认依次运行 5/10/20/50 并发档。

参数和可复制命令见 [locustfiles/ENVIRONMENT.md](./locustfiles/ENVIRONMENT.md)。Locust CSV 的
`/chat TTFT` 和 `/chat stream-close` 是人为上报的完整流指标；`/chat [headers]` 只测到响应头，不能
拿它作为对话端到端延迟。

## 6. 一轮实验的观测工件

每轮使用唯一且安全的实验 ID（允许字母、数字、`.`、`_`、`:`、`-`，最长 128 字符）。Locust 会将它
作为 `X-Benchmark-Experiment-Id` 发送；benchmark profile 会将其冻结进 `ChatMetricsSnapshot`，使
Servlet 线程、Reactor 流和异步持久化日志可以关联。benchmark profile 默认将日志写到
`benchmark/results/backend.log`，可在启动前用 `BENCHMARK_LOG_FILE` 改成单轮文件。

先记录不可变环境信息；敏感参数会被递归脱敏：

```powershell
$run = 'chat-c20-r1'
$out = "benchmark/results/$run"
New-Item -ItemType Directory -Force -Path $out | Out-Null
python -m benchmark.tools.experiment_manifest --repo . --output "$out/manifest.json" `
  -p "experimentId=$run" -p 'scenario=conversation' -p 'concurrency=20' `
  -p 'model=default' -p 'streamIdleTimeoutMs=3000'
```

压测期间另开终端采样 Java 进程资源和模型韧性状态。`BENCHMARK_ADMIN_TOKEN` 默认保存原始 JWT；只有
代理明确要求时才设置 `BENCHMARK_AUTHORIZATION_PREFIX='Bearer '`：

```powershell
$env:BENCHMARK_ADMIN_TOKEN = '<raw-admin-jwt>'
python -m benchmark.tools.resource_sampler --port 8080 --interval 1 --duration 600 `
  --output "$out/resources.csv" `
  --resilience-url 'http://localhost:8080/benchmark/resilience/models' `
  --resilience-output "$out/resilience.jsonl"
```

资源 CSV 包含进程/系统 CPU、RSS/VMS、线程、句柄及系统内存。resilience JSONL 包含模型级执行、重试、
空闲超时、快速拒绝、降级和熔断状态迁移计数。采样器每次启动都会重建输出，避免混入上一轮数据。

## 7. 日志聚合与模型超时观测

日志聚合器识别 `主对话响应指标` 和 `AI消息附属持久化指标`，可按实验 ID、场景、模型、状态及 UTC
时间窗过滤，输出成功率、错误分类、timeout 数、观测吞吐，以及全部数值字段的 P50/P95/P99/均值/极值：

```powershell
python -m benchmark.tools.log_aggregator benchmark/results/backend.log `
  --experiment-id $run --scene ONLINE --output "$out/log-summary.json"
```

模型 timeout 不能只看客户端失败率，应至少交叉核对：

- `log-summary.json` 中失败样本的 `errorCounts.TIMEOUT` / `timeoutCount`；
- `resilience.jsonl` 或故障场景终态快照中的 `timeoutEvents`、`retryEvents`、`fallbackTriggers`；
- TTFT 与 stream-close 的 Locust 分位数，以及服务端 `ttftMs` / `totalMs`；
- timeout 前已经输出 token 的请求不得重试或降级，以免客户端收到重复正文。

验证首 token 前超时可把故障模型切到 `HANG`，并保证客户端 read timeout 大于服务端
`BENCHMARK_MODEL_STREAM_IDLE_TIMEOUT_MS` 及完整重试/降级预算。

## 8. 生成报告

报告渲染器只引用已有工件；缺失项写成 `N/A`，不会自动编造简历数字：

```powershell
python -m benchmark.tools.render_report --manifest "$out/manifest.json" `
  --locust-stats "$out/chat-c20-r1_stats.csv" `
  --log-summary "$out/log-summary.json" `
  --resources "$out/resources.csv" `
  --resilience "$out/resilience.jsonl" `
  --output "$out/report.md"
```

多轮并发档可重复传 `--locust-stats`、`--resources` 和 `--resilience`。报告模板位于
[report-template.md](./report-template.md)；只有在 manifest 中显式登记、且来源与实验条件可追溯的结论和
“简历候选数字”才会进入最终章节。

## 9. 文档索引管线实验

索引实验工具位于 `benchmark/ingestion/`。当前口径以 [实验矩阵](ingestion/experiment-matrix.yaml) 和 [OpenSpec 规范](../openspec/specs/ingestion-benchmark-suite/spec.md) 为准。
[历史实验计划](../docs/archive/ingestion-benchmark-plan.md) 记录迁移前的 PgVector 实验。安装仅供 benchmark 使用的依赖：

```powershell
python -m pip install -r benchmark/ingestion/requirements.txt
```

### 9.1 生成与冻结语料

生成器只写确定性的合成内容；同一 generator version、seed 和参数会得到相同文件及 SHA-256。
每个结构段都有文档内唯一编号，避免预处理去重改变负载。

```powershell
python -m benchmark.ingestion corpus generate ingest-medium-24
python -m benchmark.ingestion corpus generate ingest-large-1
python -m benchmark.ingestion corpus generate ingest-real-8
python -m benchmark.ingestion corpus generate ingest-format-smoke
python -m benchmark.ingestion corpus verify benchmark/ingestion/corpus/ingest-medium-24/manifest.json
```

生成器不从字符数猜测 chunk 数。首次隔离 warm-up 使用生命周期脚本的
`-CalibrateOnWarmup`，从后端 `文档入库指标` 获取预处理后的真实 chunk 数，并原子写回 manifest。
后续 measured rounds 必须使用已冻结 manifest，否则 runner 拒绝执行。

### 9.2 校验实验矩阵

版本化矩阵包含 P0 的 A0–A4、P1 的 W/C/F 与 EB，以及 P2 的 Elasticsearch Bulk、Q 和
R0/R1/R2。以下命令在启动后端或写数据前完成默认值解析、未知字段、重复 ID、正整数范围、
Mock/真实模式与废弃 `document-concurrency` 校验：

```powershell
python -m benchmark.ingestion matrix --group A4
python -m benchmark.ingestion matrix --group A4 --environment
```

Executor 和模型模式均为启动期配置，每个组都必须由生命周期脚本启动新的后端实例。
禁止在一个已启动实例上假设 W/C/Q 已热更新。

### 9.3 运行一个组

先准备隔离的 MySQL、Redis DB 和 Elasticsearch 索引，按本指南初始化 MySQL，并设置 benchmark-only
凭据。生命周期脚本校验矩阵、启动隐藏的 Maven/Java 进程、验证监听进程确实是本次 launcher 的
后代、等待就绪、运行 warm-up/measured rounds，最后只终止本次记录的 PID：

```powershell
./benchmark/ingestion/run-ingestion-group.ps1 `
  -Group A0 `
  -CorpusManifest benchmark/ingestion/corpus/ingest-medium-24/manifest.json `
  -KnowledgeBaseId 1 `
  -CalibrateOnWarmup
```

正常重入会跳过已有且正确性通过的轮次；中断后若 `batch-result.json` 已落盘，则按持久化 job ID
继续轮询。只有显式传 `-Rerun` 才创建 `-rerun-N` 目录，旧证据不会被覆盖或静默合并。

R0/R1/R2 还要求显式设置真实 provider/model/API key/base URL、关闭 `BENCHMARK_MOCK_ENABLED`，并用单独矩阵副本把
R2 的 W/C/F/EB/ESB 更新为 Mock 实验选出的 tuned 值。没有明确配额与模型元数据时 runner 会拒绝
真实供应商实验。

### 9.4 每轮工件

每轮目录固定包含：

```text
manifest.json
batch-result.json
jobs.json
jobs.csv
ingestion-log-summary.json
expected-chunks.json
resources.csv
correctness.json
calibration.json       # 仅校准轮
interruption.json      # 仅中断/错误时
```

`manifest.json` 记录 Git commit/dirty 状态、JDK/主机资源、语料 checksum、完整有效参数和
Mock/真实模式；`batch-result.json` 在提交成功后立即原子落盘。日志聚合仅接受持久化 batch/job
映射内的记录，并交叉核对 runner、durable job 与后端批次摘要。吞吐分母永远是提交到最后终态的
墙钟时间；累计 `embeddingDurationMs` 只作辅助工作量指标。

`correctness.json` 校验任务数、终态、重试次数、发布版本，以及 Elasticsearch 中 chunk 的数量、版本、唯一性和向量字段。只有通过校验的轮次进入性能统计。

### 9.5 安全清理

清理命令默认只显示 dry-run 计划。它要求 profile 精确为 `benchmark`、确认串、资源名含
`benchmark` marker、本地 endpoint，以及目标路径严格位于 `benchmark/results` 的子目录。
`handbook`、`smartticket-rag-chunks`、`ai_project`、未解析变量、仓库根和 results 根都会失败关闭。

```powershell
python -m benchmark.ingestion cleanup `
  --result-path benchmark/results/ingestion-YYYYMMDD/A0/A0-r1 `
  --acknowledgment DELETE_BENCHMARK_RUN

# 确认 dry-run 的精确 ID 后才可增加 --execute；删除结果目录还需 --delete-results。
```

删除整个专用 Elasticsearch 索引还必须同时提供
`--drop-dedicated --drop-acknowledgment DROP_DEDICATED_BENCHMARK_RESOURCES`。报告命令从不隐式调用清理。

### 9.6 统计与报告

```powershell
python -m benchmark.ingestion report `
  --results-root benchmark/results/ingestion-YYYYMMDD `
  --summary-output benchmark/results/ingestion-YYYYMMDD/summary.json `
  --output benchmark/results/ingestion-YYYYMMDD/report.md
```

批次层以五轮中位数、范围和 CV 为主，五个样本不报告 batch P95；文档 P50/P95 使用组内全部文档样本。
吞吐 CV 超过 5% 时组被标记为不稳定并建议扩到十轮。A0–A4 相邻差值只标为“顺序边际贡献”，
A0→A4 标为“组合改进”。Mock 报告始终显示“可控 Mock Embedding 基准”，不得把绝对 chunks/s
描述为第三方模型容量；真实 API 至少三轮且 provider/model 明确才具备候选资格。

### 9.7 自动验证与非正式 smoke

纯 Python 测试不连接数据库或模型 API：

```powershell
python -m unittest discover -s benchmark/tests -p "test_ingestion*.py" -v
```

隔离服务就绪后，使用仓库内 `smoke-matrix.yaml`（TXT/MD/PDF/DOCX 各一份、一个 warm-up、一个
measured round）分别执行 A0/A4：

```powershell
./benchmark/ingestion/run-ingestion-group.ps1 `
  -Matrix benchmark/ingestion/smoke-matrix.yaml -Group A0 `
  -CorpusManifest benchmark/ingestion/corpus/ingest-format-smoke/manifest.json `
  -KnowledgeBaseId 1 -CalibrateOnWarmup
```

矩阵的 `non-formal-smoke` 标签会让 manifest 保持 `formalEligible=false`。该流程只验证完整工件、
cleanup 拒绝门禁、correctness 和 report rendering，不进入正式数字。
