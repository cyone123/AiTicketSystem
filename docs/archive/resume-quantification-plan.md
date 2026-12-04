# 简历量化成果补充方案

> 目标：把简历从"做了什么技术设计"升级为"做到了什么程度、解决了多少问题、性能提升多少"。
> 结论先行：**这个项目的度量基础设施已经足够好，缺的不是埋点，是"跑出来的数字"**。绝大多数量化成果只需要设计实验、跑一轮、把日志/接口里的数据摘出来，少量需要小改进。

---

## 0. 现状诊断：为什么简历上没有数字

| 已具备（测量能力） | 缺失（测量结果） |
|---|---|
| `ChatMetrics` 每轮对话输出 ttftMs / modelTtftMs / retrievalMs / generationMs / 吞吐 / token 的完整日志行 | 没有任何一份基准报告：不同并发下 TTFT 是多少？异步持久化省了多少毫秒？ |
| `getStatistics()` 返回近 10 天 TTFT/总耗时的 **avg + P95** 折线数据 | `model_call_log` 里没有成规模的真实样本 |
| `IngestionMetrics` 单文档全链路耗时（解析/预处理/嵌入/PgVector/ES 分段计时 + 批次数） | 没跑过"串行 vs 并发"、"batch 8 vs 30/110"的对比实验 |
| RAG 评估体系：11 项指标（Recall@K/MRR/NDCG/Faithfulness/Answer Correctness…）+ A/B 对比接口 | 数据集只有 6 条种子样例；没做过 Hybrid vs 纯向量 vs 纯 BM25 的消融实验 |
| Resilience4j 精确参数（3 次重试、500ms×2 退避、50% 熔断阈值、30s 半开）+ 降级日志 | 没做过故障注入实验，"降级保障可用性"没有数字支撑 |
| 后端 86 个 @Test + Python worker 17 个 test | 简历没提测试覆盖，浪费了这个工程化证明 |

**核心思路：每一条简历 bullet 都补一个"实验 → 数字 → 话术"闭环。** 下面按简历现有 8 条 bullet 逐条给方案，按投入产出比标注优先级（P0 = 必做，P1 = 值得做，P2 = 有余力再做）。

---

## 1. Hybrid RAG 检索质量消融实验 【P0，最有说服力】

这是全简历最值得投入的一块：**RAG 评估体系本身就是为这个实验造的**，而且"用自建评估体系量化验证自建检索架构"是一个自洽的强故事。

### 前置修正（必须先做）

- `application.yaml` 中 `rag.elasticsearch.enabled=false`、`rag.reranker.enabled=false` —— **默认是关的**。做消融实验前先启 ES、开混合检索；rerank 组需要 Cohere key 可用。
- `RagTraceCollector.rerankScores` 有字段但**没有任何写入点，恒为 `{}`**。如果要写"记录 rerank 分数"，先补上这个写入（在 `ResilientContentAggregator` rerank 成功分支里把分数塞进 collector），否则简历该句删掉 rerank 分数的表述。

### 数据集建设（数字本身就是简历素材）

1. 准备一批真实感知识库文档（可以用公司规章制度类的公开模板、开源项目文档等），目标 **30~100 篇**。
2. 通过 `promote-trace`（线上 trace 一键转样例草稿）+ 手工标注，把评估集从 6 条种子扩到 **50~200 条**，覆盖 `LOCAL_KB / NO_ANSWER / TICKET_ESCALATION` 等路由类别，标注 `expectedSourceDocIds` / `expectedChunkIds`。
3. 数据集规模、类别覆盖本身可写进简历（"构建 N 条标注样例的评估集"）。

### 实验矩阵（4 组配置，同一数据集、同一裁判模型）

| 组 | 配置 | 怎么切 |
|---|---|---|
| A | 纯向量 | `rag.elasticsearch.enabled=false` |
| B | 纯 BM25 | 临时配置：只挂 BM25 retriever（可加一个开关，改动很小） |
| C | Hybrid（RRF） | ES 开、reranker 关 |
| D | Hybrid + ReRank | ES 开、`rag.reranker.enabled=true` |

每组建一个 `RagEvalRun`，Python worker 跑完后用 `GET /runs/compare` + `report.py` 拿 `metricDeltas`。**注意 `rag-evaluation-guide.md` 里自己写的告诫：A/B 必须固定裁判模型配置。**

### 产出数字

- Recall@5 / Hit@5 / MRR / NDCG：A vs C 的提升幅度（预期 hybrid 对关键词类 query 提升明显）、C vs D 的 rerank 增益。
- Faithfulness / Answer Correctness 的端到端变化。
- 检索耗时代价：`ChatMetrics.retrievalMs` 各组均值（质量提升 vs 延迟代价的 trade-off 叙事）。

### 简历话术模板

> 设计 Hybrid RAG 检索架构……并**基于自建 RAGAS 评估体系在 N 条标注样例上做消融验证：相对纯向量检索，Recall@5 从 X% 提升至 Y%，MRR 提升 Z%**；ReRank 进一步将 NDCG@5 提升 W%，检索侧额外延迟控制在 T ms 内。

---

## 2. 文档索引管线吞吐基准 【P0，改动为零】

`IngestionMetrics` + 批量指标日志已经把所有数字准备好了，只需要跑对比实验。

### 实验设计

准备固定测试集（如 50 篇 PDF/Word/MD，总计 X MB、切出约 Y 千 chunk），用 `POST /document/ingest/batch` 各跑一遍以下配置，从"文档批量索引指标"日志行直接抄数：

| 对比维度 | 配置 A（基线） | 配置 B（现状） |
|---|---|---|
| 嵌入并发 | `embeddingConcurrency=1`（模拟串行） | `4` |
| 嵌入批大小 | `embeddingBatchSize=8`（类默认值） | `30`（当前实配） |
| 向量写批 | `vectorWriteBatchSize=8` | `110`（当前实配，配合 `reWriteBatchedInserts`） |

> `embeddingBatchSize` 8→30、`vectorWriteBatchSize` 8→110 是仓库里唯一留下"调优痕迹"的参数对——这个实验相当于把已做过的调优补上数据证明。

### 产出数字（日志里现成的字段）

- 批量：`totalDurationMs / averageDocumentDurationMs / averageQueueWaitMs / successCount`
- 单文档分段：`embeddingDurationMs / pgVectorWriteDurationMs / elasticsearchWriteDurationMs / chunkCount`
- 推导指标：**chunks/秒吞吐**、**批量总耗时下降百分比**、PgVector 批量写相对逐条写的耗时对比。

### 简历话术模板

> 构建异步文档索引管线……通过**有界并发嵌入（并发 4、单文档 in-flight 上限 2）与批量写优化（嵌入批 8→30、向量写批 8→110 + JDBC 批量重写），N 篇文档批量导入总耗时从 X min 降至 Y min（-Z%），嵌入吞吐达 W chunks/s**，且租约 fencing 保证 worker 崩溃后任务可被安全接管。

---

## 3. 对话链路延迟基准（TTFT / 吞吐 / 异步持久化收益） 【P1】

### 实验设计

1. **平时积累**：日常开发自测时保持真实对话流量，`model_call_log` 攒样本，直接从 `getStatistics().latencyChartData` 读 **avg/P95 TTFT** —— P95 是用 `percent_rank()` 开窗算的，本身就是可讲的实现细节。
2. **并发压测**（需补脚本，见 §8）：用 JMeter/k6 对 `GET /chat` 做 5/10/20 并发的 SSE 压测，从 `ChatMetrics` 日志聚合出各并发档的 TTFT P95、`charsPerSecond`、错误率。
3. **异步持久化收益**：做一次对照——把 `AiMessageAspect` 的 `@Async` 临时去掉（同步落库），对比两种模式下 `totalMs` 的差值，量化"异步持久化让响应链路少扛了 X ms 的 DB 写"。

### 产出数字

TTFT P95、生成吞吐（chars/s 或 tokens/s）、并发 N 下的成功率、异步 vs 同步持久化的链路耗时差。

### 简历话术模板

> 基于 Reactor Flux 实现流式响应……**并发 N 下首 token 延迟 P95 为 X ms、生成吞吐 Y tokens/s**；通过独立线程池异步持久化消息与调用日志，**将附属 DB 写出响应链路，单轮响应耗时降低约 Z ms**。

---

## 4. 弹性容错的故障注入验证 【P1，改动小、故事好】

现在这条 bullet 只有机制描述，补一个故障注入实验就有数字了。

### 实验设计

1. 配置一个**指向坏地址/坏 key 的模型**（模型工厂本来就支持运行期加模型，注入手段是现成的），前端选它发起对话。
2. 观察并统计：重试 3 次（500ms 指数退避）→ 降级到 default 模型 → 用户仍拿到完整回答。`ChatMetrics` 里 `requestedModelId != actualModelId` + `modelAttempts` 就是证据字段。
3. 连续打请求触发熔断（10 窗口 ≥50% 失败）后，验证后续请求**快速失败直接降级**（跳过重试等待），30s 后半开恢复。对比"熔断前降级耗时"vs"熔断后快速降级耗时"。
4. 顺带验证流式幂等：首 token 已出后注入错误，确认不重试不重复输出（`StreamAlreadyStartedException` 路径）。

### 产出数字

- 模拟模型故障场景下**请求最终成功率**（如 100 次请求 100% 降级成功）。
- 熔断打开后降级路径延迟从"重试全程 ~X s"降到"~Y ms 快速失败"。

### 简历话术模板

> 引入 Resilience4j 按模型维度重试/熔断/降级……**故障注入验证：目标模型完全不可用时请求成功率仍保持 100%（自动降级），熔断打开后失败转移延迟由重试全程的 X s 降至 Y ms**，流式输出幂等保护避免重试重复响应。

---

## 5. 工单状态机的并发正确性证明 【P2】

### 实验设计

- 写一个并发测试（或 JMeter 场景）：N 个线程同时对同一工单做冲突操作（如同时 assign + cancel），验证**乐观锁下不变量始终成立**：终态唯一、`ticket_status_history` 无非法迁移、失败方拿到明确的版本冲突提示。
- 统计非法状态迁移拦截率（应为 100%）。

### 简历话术模板

> 将工单流转抽象为有限状态机……**并发冲突测试下（N 线程同时操作同一工单）状态不变量保持 100% 正确，非法迁移全部被拦截**，8 个状态机单元测试覆盖全部迁移路径。

---

## 6. RAG Trace / 评估体系自身的量化描述 【P0，零成本改写】

这两条 bullet 不需要新实验，把已有事实数字化即可：

- Trace：记录字段可枚举（路由决策、向量/BM25/融合命中、最终 chunk、token、耗时、降级路径），支持**按采样率持久化（默认 100%，可配）+ 30 天保留期 + 一键 promote 为评估样例**。
- 评估体系：**11 项指标**（6 项确定性检索/路由指标 + 5 项 RAGAS 裁判指标）、route-aware 通过判定矩阵、**6 项默认阈值门禁**（hit@k≥0.80 / context_recall≥0.70 / faithfulness≥0.75 / answer_correctness≥0.70 / route_accuracy≥0.90 / latency≤30s）、A/B 基线对比、judge 失败时强制 fail 不发布伪造分数。
- 跑完 §1 的消融后，这条还能加一句"**支撑了 4 组检索配置的消融实验与回归验证**"。

---

## 7. 工程化证明：把测试写进简历 【P0，零成本】

现成事实：**后端 27 个测试类 / 86 个 @Test，Python worker 17 个 test**，覆盖状态机、租约 fencing、有界并发流水线、RRF 融合、P95 统计对齐、指标聚合等核心难点。简历可加一句：

> 核心链路（状态机迁移、任务租约 fencing、并发嵌入流水线、指标统计）以 **100+ 单元/集成测试**保障，配合 openspec 变更文档沉淀设计决策。

---

## 8. 需要补的工程改进（既是取数工具，也是新简历素材）

| 改进 | 工作量 | 简历价值 |
|---|---|---|
| **压测脚本**（k6 或 JMeter：SSE 对话场景 + 批量索引场景），连同结果 markdown 报告入仓库 `benchmark/` | 1~2 天 | §3 的取数工具；"建立性能基准与回归压测"本身可写 |
| **补 rerankScores 写入点**（`ResilientContentAggregator` rerank 成功分支 → collector） | 半天 | 修掉简历现有表述与实现的差距 |
| **Micrometer + Actuator + Prometheus/Grafana**（现在全链路只有 slf4j 日志，`enterprise-readiness-assessment.md` 自己点名了这个短板）。最小版：给 ChatMetrics/降级事件/熔断状态挂 Micrometer 计数器 + 一块 Grafana 面板截图 | 2~3 天 | 把"可观测体系"从日志升级为指标体系，面试展示效果好 |
| **评估数据集扩充到 50~200 条**（promote-trace + 手标） | 1~2 天 | §1 的前提；数据集规模是简历数字 |
| CI（GitHub Actions 跑 mvn test + pytest），可选加"评估门禁不过则 fail" | 1 天 | "评估结果接入 CI 门禁"是 RAG 工程化的亮点表述 |

**不建议为简历新造的东西**：K8s/容器化编排、分库分表等与项目当前体量不匹配的设施——面试追问时反而露怯。

---

## 9. 执行顺序建议（约 1~2 周业余时间）

1. **第 1 步（半天）**：零成本改写 —— §6、§7 的既有事实数字先写进简历。
2. **第 2 步（2~3 天）**：§2 索引管线基准（零代码改动，只调参数重跑）+ §4 故障注入（改动极小）。
3. **第 3 步（3~4 天）**：扩数据集 → §1 Hybrid 消融实验（先开 ES/reranker、补 rerankScores）。这是简历最核心的数字。
4. **第 4 步（2~3 天）**：压测脚本 + §3 延迟基准；有余力再上 Micrometer/Grafana 与 CI。
5. 所有实验结果落成 `benchmark/README.md` 或 `docs/benchmark-report.md` 入仓库——**面试时"数字可复现、报告在仓库里"比数字本身更值钱**。

## 10. 红线提醒（避免面试翻车）

- 所有数字必须真实跑出来，且能说清测试环境（机器配置、模型、数据集规模、并发数）。
- ES / reranker 默认关闭的事实要处理好：要么实验后默认打开，要么表述为"可配置启用"。
- `rerankScores` 恒为空、WebSocket 定时统计推送被注释未启用——修掉或不要写。
- 依赖外部 LLM API 的延迟数字（TTFT）受上游波动影响大，表述时锚定"检索耗时 / 管线耗时 / 降级延迟"这类自己可控的指标更稳。

---
