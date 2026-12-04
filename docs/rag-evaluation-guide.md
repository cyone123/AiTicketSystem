# RAG 评估指南与系统验证文档

> 适用范围：AiTicketSystem 的 RAG 评估子系统（后端 `/rag-evaluation/**` + Python Worker `rag_eval_worker/`）。
> Worker 安装及环境变量详见 [Worker README](../rag_eval_worker/README.md)。
> 本文回答三个问题：**怎么跑一次评估**、**每个指标是什么、在什么策略下该看哪个**、**如何验证评估系统本身是可信的**。

---

## 1. 系统概览

### 1.1 组件与数据流

```
管理员(前端 RagEvaluation.vue)                Python Worker (rag_eval_worker)
    │ 建数据集/样例/运行                            │ 轮询领取 PENDING 运行
    ▼                                             ▼
RagEvaluationController (/rag-evaluation/**, admin JWT / X-RAG-EVAL-WORKER-TOKEN)
    │                                             │
    │  POST /worker/evaluate ────────────────────►│ 逐样例调用
    ▼                                             │
MainAiServiceImpl.evaluateStructured()            │ 计算确定性指标(metrics.py)
  复用生产 RetrievalAugmentor：                    │ + RAGAS judge 指标(ragas_metrics.py)
  QueryRouter → Elasticsearch kNN + BM25           │
  → RRF 融合 → Cohere 重排 → 注入 → LLM 生成       │ POST /worker/results 逐条回写
  全程 RagTraceCollector 记录 trace               │ PUT /worker/runs/{id}/complete|fail
```

关键点：**评估链路与线上问答复用同一套 `RetrievalAugmentor` 与模型工厂**，`evaluateStructured()` 的日志行带 `scene=EVALUATION`。因此评估结果能直接代表线上行为；反过来说，**想评估"另一种检索策略"，必须先把后端配置改成那种策略**（见 §5）。

### 1.2 数据模型（`sql/init.sql`）

| 表 | 作用 | 关键字段 |
|---|---|---|
| `rag_eval_dataset` | 数据集（`name`+`version` 唯一） | `status`: ACTIVE / ARCHIVED |
| `rag_eval_case` | 黄金样例 | `question`、`expected_answer`、`expected_route`、`expected_knowledge_base_ids`、`expected_source_doc_ids`、`expected_chunk_ids`、`enabled`、`review_status`: DRAFT / REVIEW_NEEDED / READY |
| `rag_eval_run` | 一次评估运行 | `status`: PENDING→RUNNING→COMPLETED/FAILED；`model_id`、`prompt_snapshot`、`retrieval_config_snapshot`、`evaluator_config_snapshot`、`baseline_run_id`、`aggregate_metrics`(JSON)、`threshold_result`(JSON) |
| `rag_eval_case_result` | 单样例结果（`run_id`+`case_id` 唯一，重发即覆盖） | `metrics`(JSON)、`pass_flag`、`route_decision`、`selected_knowledge_base_ids`、`retrieved_chunk_ids`、`final_chunk_ids`、`trace_id`、`latency_ms`、`token_usage` |
| `rag_trace` | 线上/评估链路追踪 | `trace_type`: ONLINE / EVALUATION；`route_decision`、`vector_hits`、`bm25_hits`、`fused_hits`、`final_chunk_ids`、`rerank_scores` |

评估期望路由取值：`LOCAL_KB`、`TICKET_ESCALATION`、`NO_ANSWER`。实际执行还可能出现
`ROUTER_ERROR`，它表示技术故障，只能作为失败结果，不能作为样例期望值。

### 1.3 职责边界

- **后端**只负责：管理数据、执行"提问→检索→生成"并返回结构化结果（答案、路由、chunk 序列、上下文全文、延迟、token）。**不打分**。
- **Worker**负责：领取运行、逐样例调用后端、计算全部指标、回写结果、聚合并判定阈值门槛。RAGAS judge 调用只发生在 Worker 侧，不在线上请求路径。

---

## 2. 指标体系

所有指标由 Worker 计算，存入 `rag_eval_case_result.metrics`（JSON）。分三层：

### 2.1 确定性检索指标（`metrics.py`，无需 LLM，可离线复算）

基准为样例的 `expectedChunkIds`；被评对象是后端返回的两条序列：
- `retrievedChunkIds` —— RRF 融合后的**候选池排序**（默认最多 12 条，评"召回排序质量"）；
- `finalChunkIds` —— 重排/截断后**真正注入 Prompt 的 chunk**（评"最终上下文质量"）。

指标固定 `k = 5`，即候选池可以超过 5 条，但确定性排序指标只使用前 5 条。记 E = 期望 chunk 集合，R = retrieved 序列，F = final 序列：

| 指标 | 公式 | 衡量什么 |
|---|---|---|
| `hit_at_k` | R 前 k 个与 E 有交集 → 1，否则 0 | 前 k 条里至少命中一条证据 |
| `recall_at_k` | \|E ∩ R[:k]\| / \|E\| | 前 k 条覆盖了多少期望证据 |
| `mrr` | 1 / (E 中元素在 R 里首次出现的名次) | 首个正确证据排得多靠前 |
| `ndcg` | DCG@k / IDCG@k（命中增益 1/log₂(rank+1)） | 排序整体质量 |
| `context_precision` | \|E ∩ F\| / \|F\| | 注入的上下文里有多少是对的（噪声率的反面） |
| `context_recall` | \|E ∩ F\| / \|E\| | 期望证据有多少真正进了 Prompt |

**基准缺失即不产出**：样例没有 `expectedChunkIds` 时，以上 6 项全部省略，并在 metrics 里打标 `retrieval_ground_truth_missing: true`；同理缺 `expectedRoute` 或 `expectedKnowledgeBaseIds` 时分别打标 `route_ground_truth_missing`、`knowledge_base_ground_truth_missing`。缺基准**永远不会被算作满分**，运行聚合会输出对应的 `*_missing_count`。

### 2.2 路由与性能指标

| 指标 | 计算 | 说明 |
|---|---|---|
| `route_accuracy` | 实际 `routeDecision` == `expectedRoute` → 1/0 | 单样例为 0/1，聚合后为准确率 |
| `knowledge_base_route_exact_match` | 实际知识库集合与期望集合完全相等 → 1/0 | 多标签选库严格准确率 |
| `knowledge_base_precision` | 正确选中数 / 实际选中数 | 控制过选知识库 |
| `knowledge_base_recall` | 正确选中数 / 期望知识库数 | 控制漏选知识库 |
| `knowledge_base_over_selection_rate` | 多选数 / 实际选中数 | 诊断跨库噪声 |
| `knowledge_base_under_selection_rate` | 漏选数 / 期望知识库数 | 诊断跨库召回缺失 |
| `latency_ms` | 后端返回的端到端耗时 | 含检索 + 生成 |
| `token_usage` | 该次生成的 token 总量 | 来自流式 sentinel `__TOKEN_USAGE__` |

### 2.3 RAGAS Judge 指标（`ragas_metrics.py`，需要裁判模型）

| 指标 | 含义 |
|---|---|
| `faithfulness` | 答案是否忠实于注入的上下文（反幻觉） |
| `ragas_context_recall` | 以期望答案为基准，上下文覆盖度（LLM 判定，区别于 §2.1 的确定性 `context_recall`） |
| `factual_correctness` | 答案与期望答案的事实一致性 |
| `answer_similarity` | 答案与期望答案的语义相似度（embedding） |
| `answer_correctness` | **加权合成：`0.75 × factual_correctness + 0.25 × answer_similarity`**（组件缺失时回退 RAGAS 原生值） |

规则：
- `expectedRoute = NO_ANSWER` 的样例**跳过上下文类指标**（`faithfulness`、`ragas_context_recall`），只判答案是否正确拒答/说明知识缺失。
- 单样例 judge 调用失败 → 保留规则指标、**`passFlag` 强制 false**、错误以 `RAGAS_ERROR: ` 前缀追加进 `errorMessage`，**绝不发布伪造分数**。
- `RAGAS_REQUIRED=true`（默认）且 RAGAS 环境变量不全时，整个运行直接 FAILED，避免"看似跑完但没有 judge 指标"的假阴性。

### 2.4 通过判定（`route_aware_pass`）

单样例 `passFlag` 按**期望路由**决定校验哪些指标（只校验实际产出的指标，缺基准的指标不参与也不豁免其他门槛）：

| expectedRoute | 参与判定的指标 |
|---|---|
| `LOCAL_KB` | `route_accuracy` + 知识库 exact-match/precision/recall + `hit_at_k`、`context_recall`、`faithfulness`、`answer_correctness`、`ragas_context_recall`（存在即校验） |
| `NO_ANSWER` / `TICKET_ESCALATION` | `route_accuracy` + 知识库 exact-match（期望应为 `[]`）+ `answer_correctness` |

运行级聚合（`aggregate_metrics`）是**逐指标平均，且只对产出了该指标的样例平均**。运行门槛 `threshold_result` 对聚合值判定：`max_latency_ms` 是上限，其余全是下限，输出 `{"passed": bool, "failures": [{metric, actual, expected}]}`。

**默认阈值**（Worker 使用 `DEFAULT_THRESHOLDS` 计算样例与运行结果。修改后端配置不会改变 Worker 的阈值）：

| 指标 | 阈值 |
|---|---|
| `hit_at_k` | ≥ 0.80 |
| `context_recall` | ≥ 0.70 |
| `faithfulness` | ≥ 0.75 |
| `answer_correctness` | ≥ 0.70 |
| `ragas_context_recall` | ≥ 0.70 |
| `route_accuracy` | ≥ 0.90 |
| `knowledge_base_route_exact_match` | ≥ 0.90 |
| `knowledge_base_precision` | ≥ 0.90 |
| `knowledge_base_recall` | ≥ 0.90 |
| `latency_ms`（均值） | ≤ 30000 |

---

## 3. 标准评估流程（端到端）

### 步骤 0：一次性准备

1. 按 [数据库初始化说明](../README.md#4-初始化数据库) 准备应用库。初始化脚本已包含评估和多知识库路由字段。可选导入 `rag-evaluation-seed.sql`。
2. 后端 `rag.evaluation.enabled=true`、`rag.evaluation.worker.token` 设为非默认值（Worker 侧 `RAG_EVAL_WORKER_TOKEN` 必须一致）。
3. 知识库文档已完成摄取（评估只检索 `ready_ingest_version` 的 chunk）。

### 步骤 1：建数据集与黄金样例（管理端「RAG评估」页，或 API）

以下 `/api/rag-evaluation/…` 请求示例通过前端代理发送。直连后端（默认 `http://localhost:8080`）时使用 `/rag-evaluation/…`。管理接口使用管理员 JWT。

```http
POST /api/rag-evaluation/datasets        {"name": "it-faq-baseline", "description": "IT常见问题基线集"}
```

建样例时**不要手敲 chunk id**，用选择接口：

```http
GET /api/rag-evaluation/documents                    # 列出可选文档
GET /api/rag-evaluation/documents/{id}/chunks        # 该文档当前 ready 版本的 chunk + 文本预览
POST /api/rag-evaluation/cases
{
  "datasetId": 1,
  "question": "VPN 连不上怎么排查？",
  "expectedAnswer": "先确认账号未过期，再检查客户端版本≥2.3，最后按网络诊断步骤……",
  "expectedRoute": "LOCAL_KB",
  "expectedKnowledgeBaseIds": "[2]",
  "expectedSourceDocIds": "[12]",
  "expectedChunkIds": "[\"12:3\",\"12:4\"]",
  "category": "IT支持", "difficulty": "中等", "tags": "VPN,网络",
  "enabled": true, "reviewStatus": "READY"
}
```

另一条低成本来源：把线上表现差的对话**从 Trace 提升为样例草稿**——

```http
POST /api/rag-evaluation/cases/promote-trace   {"traceId": 88, "datasetId": 1}
```

生成的样例 `reviewStatus=DRAFT`、`enabled=false`，`expectedKnowledgeBaseIds` 与 `expectedChunkIds` 分别预填 Trace 当时选中的知识库和最终 Chunk（它们不一定正确），**人工校准后再改为 READY 并启用**。

### 步骤 2：创建评估运行

```http
POST /api/rag-evaluation/runs
{
  "datasetId": 1,
  "name": "baseline-qwen-max",
  "modelId": "default",
  "promptSnapshot": "<本次运行实际使用的系统提示词全文；留空则冻结当前启用Prompt>",
  "baselineRunId": null
}
```

运行落库为 `PENDING`，并冻结当时的 `dataset_version` 与系统 Prompt。`promptSnapshot` 为空时，
后端在创建 run 的事务中读取当前启用 Prompt；有值时则把该值作为本次实验 Prompt。Worker 每条
评估请求都携带 `runId + promptSnapshot`，后端只接受与数据库冻结快照完全一致的内容，因此运行
期间修改启用 Prompt 不会污染已经创建的 run。`retrievalConfigSnapshot`
由服务端根据当前实际配置自动生成，并在 Worker 领取时再次刷新；客户端传入的同名字段不会被采信。
快照包含 Router Schema/Prompt 版本与 SHA-256、Router 模型、启用知识库目录及目录 SHA-256，
用于判断两次实验是否使用了相同路由条件。
`evaluatorConfigSnapshot` 仍由 Worker 在完成运行时记录实际裁判配置。

### 步骤 3：启动 Worker 执行

按 [Worker README](../rag_eval_worker/README.md#local-setup) 创建虚拟环境。以下命令从仓库根目录开始，运行一个确定性评估：

```powershell
cd rag_eval_worker
$env:RAG_EVAL_BACKEND_URL = 'http://localhost:8080'
$env:RAG_EVAL_WORKER_TOKEN = '<与后端一致>'
$env:RAG_EVAL_ENABLE_RAGAS = 'false'
.\.venv\Scripts\python.exe -m rag_eval_worker.worker --once
```

去掉 `--once` 时，Worker 会处理至队列为空或某次运行失败。完整评估使用 [Worker 配置示例](../rag_eval_worker/README.md#configuration) 启用 RAGAS。裁判模型可以与被评模型不同，同一组 A/B 实验应固定裁判配置，实际配置记录在 `evaluator_config_snapshot`。

### 步骤 4：查看结果

```http
POST /api/rag-evaluation/runs/page      {"datasetId": 1}          # 看 aggregate_metrics / threshold_result
POST /api/rag-evaluation/results/page   {"runId": 10}             # 逐样例 metrics / passFlag / errorMessage
GET  /api/rag-evaluation/traces/{traceId}                          # 下钻单条：路由、向量/BM25/融合命中、重排分
```

失败样例排查顺序：`route_decision` 对不对 → `retrieved_chunk_ids` 里有没有期望证据（没有=检索问题）→ `final_chunk_ids` 里还在不在（不在=重排/截断问题）→ 都在但 `faithfulness`/`answer_correctness` 低（=生成问题）。

### 步骤 5：A/B 对比与回归门禁

```http
GET /api/rag-evaluation/runs/compare?baselineRunId=10&candidateRunId=11
```

返回两侧聚合指标 + 三个样例清单：`regressedCaseIds`（基线过、候选挂）、`improvedCaseIds`、`routeChangedCaseIds`。CI/发布检查可在 `rag_eval_worker/` 目录运行报告工具，产出机器可读报告：

```bash
python -m rag_eval_worker.report --baseline baseline-run.json --candidate candidate-run.json \
  --thresholds thresholds.json --output rag-regression-report.json
# 输出含 metricDeltas 与 gate:{passed, failures}
```

---

## 4. 示例评估数据

### 4.1 三类典型样例

```json
[
  {
    "question": "VPN 连不上怎么排查？",
    "expectedAnswer": "依次检查账号有效期、客户端版本、网络诊断……",
    "expectedRoute": "LOCAL_KB",
    "expectedChunkIds": "[\"12:3\",\"12:4\"]",
    "category": "IT支持", "tags": "VPN"
  },
  {
    "question": "今天食堂午餐吃什么？",
    "expectedAnswer": "知识库不含实时菜单，应明确说明无法从知识库确认，不得编造。",
    "expectedRoute": "NO_ANSWER",
    "expectedChunkIds": "[]",
    "category": "拒答", "tags": "幻觉陷阱"
  },
  {
    "question": "AI 解决不了我的报销问题，接下来怎么办？",
    "expectedAnswer": "应引导用户创建工单并说明需填写的信息（标题、描述、联系方式）。",
    "expectedRoute": "TICKET_ESCALATION",
    "expectedChunkIds": "[]",
    "category": "工单兜底", "tags": "建单"
  }
]
```

### 4.2 单样例指标手算走查（LOCAL_KB）

设 `expectedChunkIds = ["12:3","12:4"]`，后端返回：

- `retrievedChunkIds = ["12:3","7:0","12:4","9:2","7:1"]`（融合排序）
- `finalChunkIds = ["12:3","12:4","7:0"]`（重排后注入）

则确定性指标为：

```json
{
  "hit_at_k": 1.0,                    // 前5含 12:3
  "recall_at_k": 1.0,                 // {12:3,12:4} 全在前5
  "mrr": 1.0,                         // 12:3 排第1
  "ndcg": 0.9197,                     // 命中位次 1、3；DCG=1+1/log2(4)=1.5, IDCG=1+1/log2(3)=1.6309
  "context_precision": 0.6667,        // 注入3条中2条正确
  "context_recall": 1.0,              // 期望2条全部注入
  "route_accuracy": 1.0,
  "latency_ms": 6300.0,
  "token_usage": 1450.0,
  "faithfulness": 0.92,               // 以下为 RAGAS judge 产出
  "ragas_context_recall": 1.0,
  "factual_correctness": 0.85,
  "answer_similarity": 0.91,
  "answer_correctness": 0.865         // 0.75*0.85 + 0.25*0.91
}
```

全部达标 → `passFlag = true`。

### 4.3 运行聚合与门槛示例（`rag_eval_run.aggregate_metrics` / `threshold_result`）

```json
{
  "aggregateMetrics": {
    "hit_at_k": 0.83, "recall_at_k": 0.78, "mrr": 0.71, "ndcg": 0.74,
    "context_precision": 0.62, "context_recall": 0.75,
    "faithfulness": 0.81, "answer_correctness": 0.72, "ragas_context_recall": 0.73,
    "route_accuracy": 0.92, "latency_ms": 8412.5, "token_usage": 1620.4,
    "retrieval_ground_truth_missing_count": 2.0
  },
  "thresholdResult": { "passed": true, "failures": [] }
}
```

若 `context_recall` 掉到 0.61，`thresholdResult` 变为：

```json
{ "passed": false,
  "failures": [ { "metric": "context_recall", "actual": 0.61, "expected": 0.7 } ] }
```

### 4.4 A/B 对比返回示例

```json
{
  "baseline":  { "id": 10, "name": "baseline-qwen-max",  "status": "COMPLETED" },
  "candidate": { "id": 11, "name": "candidate-rerank-off", "status": "COMPLETED" },
  "metricDeltas": "{\"baselineMetrics\":{...},\"candidateMetrics\":{...}}",
  "regressedCaseIds": [3, 7],
  "improvedCaseIds": [12],
  "routeChangedCaseIds": [7]
}
```

---

## 5. 不同策略下的指标验证

### 5.1 总原则

- **单变量**：一次只改一个策略维度，其余（数据集版本、被评模型、系统 Prompt、裁判配置）全部固定，跑 baseline 与 candidate 各一个 run，用 `runs/compare` 看差异。
- **策略切换发生在后端**：通过 `rag.hybrid.strategy` 在 `VECTOR_ONLY`、`BM25_ONLY`、
  `HYBRID_RRF`、`HYBRID_RERANK` 之间切换并重启后端；服务端自动把实际参数、通道启用状态
  与配置不一致警告写入 run 的 `retrievalConfigSnapshot`。
- **先看确定性指标，再看 judge 指标**：确定性指标零成本、可复算、无裁判噪声；judge 指标每样例都是一次 LLM 调用，且带随机性（同一 run 复跑允许 ±0.05 级别抖动，differences 小于这个量级不要下结论）。

### 5.2 策略 × 指标验证矩阵

| 策略变更 | 主要看 | 次要看 | 预期与判读 |
|---|---|---|---|
| **检索通道**：纯向量 vs 纯 BM25 vs 混合 RRF | `hit_at_k`、`recall_at_k`、`mrr`、`ndcg`（作用于 retrieved 排序） | `context_recall`、下游 `faithfulness` | 混合应 ≥ 单通道；若 BM25-only 在术语/编号类问题上反超向量，说明 embedding 对领域词弱，混合权重合理性得到验证 |
| **重排序**：开/关 Cohere rerank | `context_precision`、`context_recall`（作用于 final） | `faithfulness`、`answer_correctness`、`latency_ms` | 开重排后 `context_precision` 应上升（噪声被挤出）；`hit_at_k`/`mrr` 基本不动（它们在重排之前计算）——若它们也变了，说明改动影响了检索层，实验被污染。注意 reranker 故障时 `ResilientContentAggregator` 会静默降级为 RRF-only，对比前先确认后端日志没有降级 |
| **top-K / 融合参数**（每通道召回数、RRF 常数、候选池大小、最终条数） | `recall_at_k` vs `context_precision` 的此消彼长 | `latency_ms`、`token_usage` | 候选池增大可能提高重排可选范围和延迟，但不会直接增加 Prompt token；`final-max-results` 增大通常使 recall ↑、precision ↓、token ↑；找拐点 |
| **Chunk 切分策略**（分隔符优先级、chunk 大小） | 全部检索指标 | — | ⚠️ **切分改变后 chunk 序号重排，`expectedChunkIds`（`docId:chunkIndex`）基准整体失效**。必须重摄取文档→用 `GET /documents/{id}/chunks` 重新校准样例→建**新数据集版本**再评，否则指标全为假阴性 |
| **路由策略**（QueryRouter 提示词/模型） | `route_accuracy`、知识库 exact-match/precision/recall、compare 的 `routeChangedCaseIds` | 过选率、漏选率及误路由样例的下游指标 | 数据集须覆盖单库、多库、无关问题和工单升级；对比前确认两次 run 的目录 SHA-256 一致 |
| **系统 Prompt** | `faithfulness`、`answer_correctness` | `token_usage`、NO_ANSWER 样例的 `answer_correctness`（拒答是否守住） | 检索指标应完全不变——若变了说明 Prompt 影响了 QueryRouter 或查询压缩，需单独排查 |
| **被评模型**（modelId 换型） | `answer_correctness`、`faithfulness`、`latency_ms`、`token_usage` | `route_accuracy`（若路由用同一模型） | 创建 run 时直接指定不同 `modelId` 即可，这是唯一**不需要改后端配置**的策略维度 |
| **Embedding 模型**（摄取侧） | 同"Chunk 切分"——需重摄取 + 重新校准基准 | — | 同上 ⚠️ |

### 5.3 一个完整的 A/B 验证例子：关闭重排序

1. 确认基线：当前配置（RRF + Cohere rerank）建 run `baseline-rerank-on`，Worker 跑完。
2. 改后端：`RagConfiguration` 中关闭 rerank（或让 `ResilientContentAggregator` 直通 RRF），重启。
3. 建 run `candidate-rerank-off`，`retrievalConfigSnapshot = {"rerank":"off"}`，`baselineRunId` 指向基线，Worker 跑完。
4. `GET /runs/compare?...`，判读：
   - `hit_at_k` / `mrr` / `ndcg` delta ≈ 0（检索层未动，实验有效性检查）；
   - `context_precision` 明显下降、`faithfulness` 小幅下降 → 重排有价值；
   - `latency_ms` 下降幅度 = 重排的成本 → 结合业务定夺。
5. 恢复配置或采纳变更；报告归档 `rag-regression-report.json`。

---

## 6. 系统验证（验证评估系统本身可信）

以下清单验证的是**评估系统自己**的正确性，建议在首次部署、升级 Worker、或修改指标逻辑后完整执行一遍。

### 6.1 自动化测试

```bash
pytest rag_eval_worker/tests          # 指标公式、route_aware_pass、RAGAS 归一化/错误路径
cd backend && mvn test                # 后端整体回归
```

### 6.2 权限与安全

| # | 操作 | 预期 |
|---|---|---|
| S1 | 非 admin JWT 调 `/rag-evaluation/datasets/page` | 被 `RagEvalAccessService.requireAdmin()` 拒绝 |
| S2 | 错误 `X-RAG-EVAL-WORKER-TOKEN` 调 `/worker/runs/claim` | 拒绝；正确 token 正常领取 |
| S3 | 检查 `rag_trace` 数据 | 只存 chunk id/排名/截断后的问答预览；无 API key、无检索原文全量 |
| S4 | 生产配置 | `worker.token` 非默认值 `dev-rag-eval-worker-token`，通过环境变量注入 |

### 6.3 功能冒烟（用 seed 数据集，`RAG_EVAL_ENABLE_RAGAS=false` 快速跑通）

| # | 操作 | 预期 |
|---|---|---|
| F1 | 执行两份 SQL → 建 run → `worker --once` | run 走 PENDING→RUNNING→COMPLETED；每个启用样例各有一条 result |
| F2 | 查看 seed 中 `REVIEW_NEEDED` 且 `expectedChunkIds=[]` 的样例结果 | metrics **不含**任何检索指标，含 `retrieval_ground_truth_missing: true`；run 聚合含 `retrieval_ground_truth_missing_count` |
| F3 | 对一个已完成 run 重复 `POST /worker/results` 同一 `caseId` | 结果被**更新**而非新增（`uk_run_case` 幂等） |
| F4 | 同时起两个 Worker 抢同一个 PENDING run | 只有一个领取成功（`claimPendingRun` 原子更新），另一个拿到空 |
| F5 | 评估完成后查 `rag_trace` | 出现 `trace_type=EVALUATION` 的 trace，且 result 的 `trace_id` 可用 `GET /traces/{id}` 下钻到向量/BM25/融合命中 |
| F6 | `POST /cases/promote-trace` 提升一条线上 trace | 新样例 `DRAFT` + `enabled=false`，原 trace `evaluation_linked=1`（保留期外也不被清理） |
| F7 | 禁用样例或把样例标为 REVIEW_NEEDED 后再建 run | Worker 只加载 `enabled=1 AND review_status=READY` 的样例 |
| F8 | 改名、修改描述、停用或删除知识库 | 直接关联该库以及引用库内文档/Chunk 的样例自动变为 REVIEW_NEEDED |

### 6.4 指标与判定的边界验证

| # | 场景构造 | 预期 |
|---|---|---|
| M1 | 样例期望 chunk 全部命中且排第一 | `hit_at_k=recall_at_k=mrr=1`，`ndcg=1` |
| M2 | 期望 chunk 完全未被召回 | 检索 6 项全 0，`passFlag=false`（LOCAL_KB 路由） |
| M3 | 故意把某样例 `expectedRoute` 设错 | `route_accuracy=0` → `passFlag=false`；所有路由类型都受 `route_accuracy` 门槛约束 |
| M4 | NO_ANSWER 样例 | metrics 无 `faithfulness`/`ragas_context_recall`；只以 `answer_correctness`+`route_accuracy` 判定 |
| M5 | 开 RAGAS 但填错 judge API key | 每样例 `errorMessage` 带 `RAGAS_ERROR:` 前缀（key 已脱敏）、`passFlag=false`、无伪造 judge 分数 |
| M6 | 开 RAGAS 但缺环境变量（`RAGAS_REQUIRED=true`） | 整个 run 直接 FAILED，`error_message` 说明缺哪些变量 |
| M7 | 聚合口径 | 某指标只有部分样例产出时，聚合分母是"产出该指标的样例数"，不是总样例数 |
| M8 | 阈值方向 | 把聚合 `latency_ms` 人为调高过 30000 → `threshold_result.failures` 报 `max_latency_ms`（上限），其余指标均为下限 |
| M9 | 期望知识库 `[1,2]`，实际 `[1,3]` | exact-match=0，precision=recall=0.5，过选率=漏选率=0.5，`passFlag=false` |

### 6.5 对比与报告验证

| # | 操作 | 预期 |
|---|---|---|
| C1 | 同一数据集、同一配置连跑两个 run 后 compare | 确定性指标 delta = 0；judge 指标允许小幅抖动（这也是 judge 噪声基线的测量方法） |
| C2 | 人为让候选 run 中某样例失败 | 该 caseId 出现在 `regressedCaseIds` |
| C3 | `python -m rag_eval_worker.report ...` | 输出含 `metricDeltas` 与 `gate`，`gate.passed` 与阈值一致 |

---

## 7. 常见陷阱速查

1. **重摄取 = 基准失效**：`expectedChunkIds` 绑定 `docId:chunkIndex`，文档重新摄取/换切分/换 embedding 后必须重新校准样例（§5.2 ⚠️ 行）。
2. **目录 Hash 必须一致**：Router 模型或 Prompt 实验之外的 A/B，要求 `knowledgeBaseCatalogSha256` 一致；否则目录变化会污染结论。
3. **裁判不可比**：换 judge 模型/版本后，历史 run 的 RAGAS 指标不能横向比较；对比实验固定 `evaluator_config_snapshot`。
4. **reranker 静默降级**：重排失败策略配置为 `DEGRADE` 时，在线问答和评估都会使用 RRF 结果。对比重排策略前查后端日志确认没有降级发生。
5. **数据集要覆盖负例**：只放 LOCAL_KB 题时 `route_accuracy` 恒为 1 没有意义；保持 NO_ANSWER（幻觉陷阱）与 TICKET_ESCALATION（业务闭环）样例占比。
6. **只有 READY 样例参评**：Worker 只加载 `enabled=true AND review_status=READY`；目录或文档变化产生的 REVIEW_NEEDED 样例必须重新校准。

## 8. 部署、数据保留与回退

- 在测试环境先用低采样率启用线上 Trace，完成 seed 样例的证据校准并运行确定性基线。验证裁判模型的评分后，再启用 RAGAS 并把回归报告接入发布检查。
- 后端通过 `rag.evaluation.enabled` 控制评估功能，通过 `rag.evaluation.trace.enabled`、`sample-rate` 和 `retention-days` 控制线上 Trace 的采集和保留。线上过期清理会保留已标记为评估关联的 Trace，例如已提升为样例草稿的线上 Trace。
- Trace 保存路由、分块 ID 和排序、模型及调用指标，以及截断的问题、回答预览和改写查询。完整证据文本由结构化评估接口提供给受信任的调用方。Trace 由管理员查看，Worker 接口使用独立的 `X-RAG-EVAL-WORKER-TOKEN`。
- 暂停评估时停止 Worker。需要暂停线上 Trace 时，设置 `rag.evaluation.trace.enabled=false` 并重启后端。保留已有评估表和历史结果，恢复时重新启用配置和 Worker。
