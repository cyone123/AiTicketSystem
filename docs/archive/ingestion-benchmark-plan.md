# 索引管线基准实验计划

> 状态：计划已冻结，等待实现实验设施与正式跑数。
>
> 目标：在隔离、可复现的环境中，量化文档索引管线中批处理、有界并发、PgVector 批量写和 Elasticsearch Bulk 写入的性能收益，并形成可追溯的简历量化证据。

## 1. 实验问题

本轮实验需要回答以下问题：

1. 当前组合配置相对串行基线将批量索引总耗时降低了多少，吞吐提升了多少？
2. Embedding Batch、PgVector Batch、单文档内部并行、多文档 Worker 并行分别贡献了多少边际收益？
3. `worker-count` 和 `embedding-concurrency` 的吞吐拐点在哪里，继续提升并发是否只会增加资源占用和排队？
4. `embedding-max-in-flight-per-document` 如何平衡大文档速度与多文档公平性？
5. Embedding、PgVector 和 Elasticsearch 的批大小分别应取多少？
6. 可控 Mock 环境得到的相对收益能否在真实 Embedding API 下复现？

## 2. 边界与非目标

### 2.1 纳入范围

- 文件解析、文本清洗、切片、去重和质量过滤；
- 有界并发 Embedding；
- PgVector 增量批量写；
- 可选 Elasticsearch Bulk 写；
- 文档 Worker 调度、排队、任务状态和重试结果；
- Java 进程 CPU、内存、线程等资源指标；
- 索引结果的版本、行数、唯一性和可见性校验。

### 2.2 不纳入范围

- 上传文件到 MinIO 的耗时；
- RAG 检索质量和回答质量；
- 前端交互性能；
- 生产环境容量外推；
- 故障恢复、租约 fencing 的专项压测；
- 修改 Chunk 切分策略或 Embedding 模型质量。

## 3. 参数记号

| 记号 | 配置项 | 含义 |
|---|---|---|
| `W` | `rag.ingestion.worker-count` | 同时处理的文档数量 |
| `C` | `rag.ingestion.embedding-concurrency` | 全局并发 Embedding 请求上限 |
| `Q` | `rag.ingestion.embedding-queue-capacity` | Embedding Executor 有界队列容量 |
| `F` | `rag.ingestion.embedding-max-in-flight-per-document` | 单文档未完成 Embedding Batch 上限 |
| `EB` | `rag.ingestion.embedding-batch-size` | 单次 Embedding 请求的 chunk 数 |
| `VB` | `rag.ingestion.vector-write-batch-size` | 单次 PgVector `addAll` 的记录数 |
| `ESB` | `rag.ingestion.elasticsearch-bulk-batch-size` | 单次 Elasticsearch Bulk 的记录数 |
| `P` | `embedding-store.maximum-pool-size` | PgVector HikariCP 最大连接数 |

`rag.ingestion.document-concurrency` 不再对应有效属性，不得作为实验变量或写入实验结论。

## 4. 固定控制条件

除被测变量外，所有实验固定以下条件：

| 条件 | 固定值/规则 |
|---|---|
| Spring Profile | `benchmark` |
| Mock Embedding 维度 | 1024 |
| Mock Seed | 固定为同一值 |
| Mock Embedding 延迟 | 主实验固定 100 ms/批；25 ms 仅作快速冒烟 |
| Embedding Queue | `Q=8`，除非进行队列专项实验 |
| PgVector Pool | `P=8`，除非进行连接池专项实验 |
| Elasticsearch | A/B/C 主实验关闭，D 组单独开启 |
| Chunk 策略 | 固定现有 TXT 策略，不改 chunk size/overlap |
| JVM | Java 21，同一 JVM 参数 |
| 后端实例 | 只运行 benchmark 实例，停止其他项目实例 |
| 数据资源 | 独立 MySQL、Redis DB、PgVector 表、ES 索引 |
| 代码版本 | 每份结果记录 Git commit 和 dirty 状态 |
| 后台负载 | 关闭 IDE 索引、构建、下载和其他压测任务 |

每个需要修改 Executor 或连接池参数的实验组均重启后端，禁止假设运行期修改能够重建线程池。

## 5. 性能语料

黄金评估集用于检索质量，不用于索引吞吐。索引实验单独生成以下语料：

| 数据集 | 目标规模 | 用途 |
|---|---:|---|
| `ingest-medium-24` | 24 篇 TXT，每篇约 200 chunks，总计约 4,800 chunks | 主实验、多文档吞吐与并发拐点 |
| `ingest-large-1` | 1 篇 TXT，约 2,400 chunks | 单文档 `F` 实验 |
| `ingest-real-8` | 8 篇文档，共约 600～800 chunks | 真实 Embedding API 确认 |
| `ingest-format-smoke` | TXT/MD/PDF/DOCX 各 1 篇 | 多格式正确性冒烟，不进入性能结论 |

### 5.1 语料要求

- 使用确定性生成器，输入 seed 相同则文件内容和 checksum 相同；
- 每个段落包含唯一编号，避免 Chunk 去重导致规模漂移；
- 生成后离线记录文件数、字节数、SHA-256；
- 首次预处理后冻结实际 chunk 数，而不是仅按字符数估算；
- 所有实验组必须得到相同的文件 checksum 和 chunk 总数；
- 语料只包含合成内容或明确允许使用的公开内容，不包含真实企业隐私数据。

## 6. 实验 A：优化贡献阶梯

目的：用每一步只增加一个工程机制的方式，量化当前组合优化的边际贡献。

固定使用 `ingest-medium-24`、`Q=8`、`P=8`、ES 关闭。

| 组 | W | C | F | EB | VB | 变化与目的 |
|---|---:|---:|---:|---:|---:|---|
| A0 | 1 | 1 | 1 | 8 | 8 | 完全串行基线 |
| A1 | 1 | 1 | 1 | 30 | 8 | 只增加 Embedding Batch |
| A2 | 1 | 1 | 1 | 30 | 110 | 只增加 PgVector Batch |
| A3 | 1 | 4 | 2 | 30 | 110 | 增加单文档内部并行与 Embed/Write 重叠 |
| A4 | 4 | 4 | 2 | 30 | 110 | 增加多文档 Worker 并行，即当前完整配置 |

解释口径：

- `A1 - A0`：Embedding Batch 的顺序边际收益；
- `A2 - A1`：PgVector Batch 的顺序边际收益；
- `A3 - A2`：单文档有界并发与 I/O 重叠收益；
- `A4 - A3`：多文档 Worker 并行收益；
- `A4 - A0`：当前组合方案总收益。

这些差值受引入顺序影响，报告中称为“顺序边际贡献”，不得表述为完全独立的因果比例。

## 7. 实验 B：并发容量与拐点

### 7.1 文档 Worker 寻优

固定 `C=4、F=2、EB=30、VB=110`：

| 组 | W |
|---|---:|
| W1 | 1 |
| W2 | 2 |
| W4 | 4 |
| W8 | 8 |

主要判断 `chunks/s`、文档 P95、Queue Wait P95、CPU 和 RSS。若 `W=8` 相对 `W=4` 的吞吐增益不足 10%，同时资源或尾延迟明显恶化，则将 `W=4` 视为拐点。

### 7.2 Embedding 全局并发寻优

固定 `W=4、F=2、EB=30、VB=110`：

| 组 | C |
|---|---:|
| C1 | 1 |
| C2 | 2 |
| C4 | 4 |
| C8 | 8 |

真实模型实验出现 429、超时或重试时，吞吐结果应标记为“配额受限”，并以稳定成功的最高并发作为上限候选。

### 7.3 单文档 in-flight 公平性

使用 `ingest-large-1`，固定 `W=1、C=4、EB=30、VB=110`：

| 组 | F |
|---|---:|
| F1 | 1 |
| F2 | 2 |
| F4 | 4 |

随后在 `ingest-medium-24` 上复测 F2/F4。若 F4 只改善单大文档，却显著恶化多文档 P95，则生产配置优先 F2。

## 8. 实验 C：Batch Size 寻优

### 8.1 Embedding Batch

固定 `W=4、C=4、F=2、VB=110`，对比：

- `EB=8`
- `EB=16`
- `EB=30`
- `EB=60`

观察 Embedding 请求次数、墙钟时间、吞吐、失败率和重试成本。Mock 每批固定延迟会天然偏向大 Batch，因此真实 API 至少复测 EB 8/30/60。

### 8.2 PgVector Batch

固定 `W=4、C=4、F=2、EB=30`，对比：

- `VB=8`
- `VB=32`
- `VB=64`
- `VB=110`
- `VB=220`

选择吞吐已经接近平台、但 RSS 和单批 SQL 风险更低的拐点，不以最大 Batch 为默认答案。

## 9. 实验 D：Elasticsearch Bulk

先完成向量侧寻优，再固定其最佳参数并使用新建的独立 ES 索引：

| 组 | Elasticsearch | ESB |
|---|---|---:|
| E0 | 关闭 | — |
| E25 | 开启 | 25 |
| E50 | 开启 | 50 |
| E100 | 开启 | 100 |
| E200 | 开启 | 200 |

该组同时回答：启用 BM25 镜像索引增加多少墙钟耗时，以及 ES Bulk 的合理批大小。

## 10. 实验 E：真实 Embedding API 确认

Mock 完成全部寻优后，只在 `ingest-real-8` 上运行三组：

| 组 | 配置 |
|---|---|
| R0 | A0 串行基线 |
| R1 | A4 当前配置 |
| R2 | Mock 实验选出的 tuned 配置 |

真实实验记录模型名称、时间段、API 请求数、429/超时/重试、总耗时、吞吐和估算成本。绝对吞吐优先引用真实实验；只有 Mock 结果时，所有报告和简历候选话术都必须明确标注“可控 Mock Embedding 基准”。

## 11. 执行协议

每个实验组遵循相同步骤：

1. 校验工作树、commit、机器和依赖服务；
2. 设置本组环境变量并启动 benchmark 后端；
3. 等待健康检查与 Worker 启动完成；
4. 预创建目标 PgVector 表/ES 索引，避免把建表时间计入结果；
5. 准备本轮全新的 SourceDocument 和文件副本；
6. 执行 1 次预热，不进入结果；
7. 随机顺序执行 5 次正式轮次；
8. 每轮批量提交后轮询所有 job 至终态；
9. 导出 batch/job 日志、数据库校验、资源采样和 manifest；
10. 清理本轮 benchmark 数据，再进入下一轮；
11. 若吞吐变异系数超过 5%，追加至 10 次正式轮次。

正式实验不得与默认 profile 后端、IDE 构建、依赖下载或其他压测同时运行。

## 12. 指标与公式

### 12.1 主指标

- 批量墙钟时间：批量提交时刻至最后一个任务完成；
- 索引吞吐：`成功写入总 chunk 数 / 批量墙钟秒数`；
- 单文档耗时 P50/P95；
- Queue Wait P50/P95；
- 成功率、失败数、未完成数、总 attempt 数；
- Java 进程 CPU 平均/峰值；
- RSS 平均/峰值；
- 线程数峰值。

### 12.2 辅助指标

- `embeddingBatchCount`；
- `pgVectorWriteBatchCount`；
- `elasticsearchWriteBatchCount`；
- 累计 Embedding 工作耗时；
- 累计 PgVector/ES 写耗时；
- 每轮 Speedup：`T_baseline / T_candidate`；
- 耗时下降：`1 - T_candidate / T_baseline`；
- 并行效率：`Speedup / 并发倍数`；
- 正式轮次间的中位数、范围和变异系数。

`embeddingDurationMs` 是并发批次工作耗时的累加值，不是墙钟时间，禁止作为 chunks/s 的分母。

### 12.3 统计规则

- 批量吞吐和总耗时以 5 次正式轮次的中位数为主；
- 只有 5 个批次样本时不报告批次 P95；
- 单文档 P95 使用 24×5 个文档样本计算；
- 若追加到 10 次，最终报告必须说明触发原因；
- 组间执行顺序随机化，并在 manifest 中记录实际顺序；
- 差异低于测量噪声或没有重复验证时，结论写“未观察到稳定提升”。

## 13. 正确性门禁

任一正式轮次只有同时满足以下条件才可进入性能统计：

- 所有请求文档均产生且只产生一个成功任务；
- `successCount == submittedCount`；
- `failedCount == 0`、`unresolvedCount == 0`；
- 非故障实验 `totalAttemptCount == submittedCount`；
- 每篇文档的 ready version 已发布；
- PgVector 当前版本行数与期望 chunk 数一致；
- chunk identity 无重复；
- 失败或旧版本不被 ReadyDocumentContentRetriever 暴露；
- ES 开启时 PgVector 和 ES 的当前版本 chunk 数一致；
- 日志和数据库记录可由 batchId/jobId 完整关联。

未通过门禁的轮次保留原始工件，但不得混入性能聚合。

## 14. 实验工件

建议目录结构：

```text
benchmark/
  ingestion/
    corpus/
    generate_corpus.py
    run_ingestion_experiment.py
    experiment-matrix.yaml
  results/
    ingestion-<date>/
      <group>-r<round>/
        manifest.json
        batch-result.json
        jobs.csv
        ingestion-log-summary.json
        resources.csv
        correctness.json
        backend.log
        report.md
docs/
  ingestion-benchmark-report.md
```

每份 manifest 至少包含：experimentId、组名、全部参数、语料 checksum、文件/chunk 数、Mock/真实模型信息、Git commit、dirty 状态、JDK、CPU、内存、服务地址和执行时间。

## 15. 实施前置

现有对话日志聚合器不解析索引日志。正式跑数前需要实现：

1. 确定性性能语料生成器与 chunk 数冻结工具；
2. 索引实验 runner：设置配置、提交任务、轮询终态、导出 job 数据；
3. 索引日志聚合器：解析“文档入库指标”和“文档批量索引指标”；
4. correctness validator：校验 ready version、PgVector/ES 行数与唯一性；
5. 仅作用于 benchmark 资源的清理命令；
6. 索引实验报告渲染与简历候选数字生成；
7. 对上述工具的单元测试和小规模端到端冒烟。

## 16. 优先级与停止条件

### P0：必须完成

- 性能语料和实验 runner；
- A0～A4 贡献阶梯；
- 正确性门禁；
- 原始工件和汇总报告。

### P1：建议完成

- W/C/F 拐点实验；
- EB/VB 寻优；
- 资源曲线和自动报告。

### P2：条件允许时完成

- Elasticsearch Bulk 实验；
- 真实 Embedding API 三组确认；
- PgVector Pool、Queue Capacity 专项实验。

若 P0 已获得稳定、可复现且能通过正确性门禁的结论，可以先形成简历数字；P1/P2 用于补充参数选择依据和面试追问深度。

## 17. 简历数字准入规则

只有同时满足以下条件的数字才能进入 `resume.md`：

- 至少 5 次 Mock 正式轮次，或至少 3 次真实 API 正式轮次；
- 原始日志、manifest、数据库校验和报告均可追溯；
- 清楚注明语料规模、模型类型、并发和 Batch 参数；
- 正确性门禁全部通过；
- 不用累计 Embedding 工作耗时冒充墙钟时间；
- 不将 Mock 绝对吞吐描述为真实第三方模型吞吐；
- 不把顺序边际贡献描述成完全独立的因果贡献。

最终候选话术格式：

> 在固定 N 篇、M 个 chunks 的可复现基准集上，通过有界并发 Embedding 与 PgVector 批量写，将批量索引墙钟时间从 X 降至 Y（下降 Z%），吞吐由 A 提升至 B chunks/s；在相同 chunk 数和 ready-version 正确性门禁下，任务成功率为 S%，峰值 RSS 为 R MiB。
