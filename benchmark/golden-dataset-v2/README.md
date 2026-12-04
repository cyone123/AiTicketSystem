# 企业制度与 IT 服务压力评估集 v2

v2 是在不可变的 `golden-dataset-v1` 回归层之上构建的检索压力集，用来区分
`VECTOR_ONLY`、`BM25_ONLY`、`HYBRID_RRF` 和 `HYBRID_RERANK` 四种策略。v2 不修改 v1
的 50 条案例或 8 份基础文档；`dataset_tool.py` 在校验和导入时会读取 v1 基线并把它们
与本目录的 70 条新增案例合并为 120 条。

## 规模与分层

| 项目 | v1 基线 | v2 新增 | v2 合计 |
|---|---:|---:|---:|
| 案例 | 50 | 70 | 120 |
| LOCAL_KB | 36 | 64 | 100 |
| TICKET_ESCALATION | 7 | 3 | 10 |
| NO_ANSWER | 7 | 3 | 10 |
| 文档 | 8 | 16 | 24 |
| Chunk | 52 | 232 | 284 |
| 跨知识库检索题 | 6 | 18 | 24 |

新增 64 条检索题按四个 cohort 各 16 条分组。每组 8 条单证据、8 条双证据；其中
`HYBRID_COMPLEMENTARY` 和 `RERANK_HARD_NEGATIVE` 各有 4 条三证据题，因此新增集合
正好包含 24 条单证据、32 条双证据和 8 条三证据题。新增 70 条案例中 56 条为 `DEV`、14 条为封闭 `HOLDOUT`。其中 64 条检索题包含 50 条 `DEV` 和全部 14 条 `HOLDOUT`（每个检索 cohort 保留 3～4 条）。

挑战语料集中布置同主题近邻和硬负例，覆盖：数值/时间相邻、作用域错配、历史版本、
部分正确、同词异义、跨文档重复和跨知识库相似。`chunk-catalog.json` 记录新增段落的
分类、干扰类型、对应黄金证据、生效范围和复核状态；v1 基线段落在校验中自动登记为
不可变 `GOLD/BASELINE`。

## 离线校验

只依赖 Python 标准库：

```powershell
python benchmark\golden-dataset-v2\dataset_tool.py validate
```

校验会检查：

- v1 文件哈希未变化，且 v1 50 条按原 ID 原样纳入；
- v2 案例 ID、路由分布、证据归属、四个 cohort 和 DEV/HOLDOUT 数量；
- 24 份文档、284 个段落、每段唯一证据编号及 50～100 字切分安全区间；
- 每条硬负例确实存在于 Chunk catalog，且每条证据都属于案例声明的文档/知识库；
- `chunk-catalog.json` 覆盖所有新增段落，`challenge-matrix.json` 与案例集合一致。

## 导入

前提与 v1 相同：需要管理员 JWT，并确保文档摄取 Worker 和 Elasticsearch 可用。
建议使用独立的评估数据库和索引。导入会创建/复用 `GT-企业制度-v2`、`GT-IT服务-v2`
及 `enterprise-policy-it-golden-120` v2，不会更新 v1 数据集。

```powershell
$env:RAG_EVAL_ADMIN_TOKEN = "<admin-jwt>"
$env:RAG_EVAL_BACKEND_URL = "http://localhost:8080"
python benchmark\golden-dataset-v2\dataset_tool.py apply `
  --ingest-timeout 1800 `
  --poll-interval 2 `
  --output resolved-dataset-v2.json
```

导入工具会先上传并摄取 24 份文档，再解析证据 Anchor，最后幂等写入 120 条 `READY`
案例。解析快照默认位于本目录；其中的数据库 ID 不应提交到版本库。

## Pilot 冻结协议

四组实验必须固定同一批 v2 语料摄取、Embedding、Router、Prompt 和被评模型，并使用：

- `vector-max-results=8`
- `bm25-max-results=8`
- `fusion-candidate-max-results=12`
- `final-max-results=5`

先执行检索指标 pilot，再启用昂贵的 RAGAS 重复实验。冻结验收目标见
`challenge-matrix.json`：向量和 BM25 的专长 cohort 应有至少 0.15 的 Recall@5 优势，
RRF 至少比最佳单通道高 0.10，重排 cohort 要求 Candidate Recall@12 ≥ 0.90 且最终
Context Recall/Precision 各提升至少 0.10。若未达到目标，应调整干扰密度并重新生成
解析快照，而不是修改 v1 回归层。

## 正式实验启用子集

完整 v2（120 条）作为黄金归档保留；正式 RAG 消融使用
[`formal-selection-v2-50.json`](formal-selection-v2-50.json) 中的 50 条启用样例。
选择集保留 38 条 `LOCAL_KB`、6 条 `TICKET_ESCALATION`、6 条 `NO_ANSWER`，四个
检索 cohort 各 6 条，并保留 5 条 HOLDOUT。其余 70 条仅关闭 `enabled`，不删除案例或
语料，后续需要扩展实验时可重新启用。

RAGAS 质量子集固定在 [`ragas-selection-v2-16.json`](ragas-selection-v2-16.json)：共 16 条，
包含 12 条 `LOCAL_KB`、2 条 `TICKET_ESCALATION`、2 条 `NO_ANSWER`，覆盖基线、四个检索
cohort 和 4 条 HOLDOUT。四组质量实验只评估 `faithfulness`、`answer_correctness`、
`context_recall`；非 `LOCAL_KB` 案例不计算需要知识库上下文的两个指标。
