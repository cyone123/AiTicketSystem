# 企业制度与 IT 服务黄金评估集 v1

这是一套不依赖现有业务知识库的合成黄金集，用于验证多知识库 Router、检索、重排和回答生成。
语料中的公司名称、制度和数值均为测试设定，不代表真实企业政策。

## 数据集构成

| 项目 | 数量 | 说明 |
|---|---:|---|
| 知识库 | 2 | `GT-企业制度-v1`、`GT-IT服务-v1` |
| 文档 | 8 | TXT 短段落语料，每个事实带稳定证据编号 |
| 案例 | 50 | 全部具有标准答案、目标路由、类别、难度和标签 |
| LOCAL_KB | 36 | 30 条单知识库，6 条跨知识库 |
| TICKET_ESCALATION | 7 | 用户明确要求建单或转人工 |
| NO_ANSWER | 7 | 实时信息、隐私、外部领域及提示对抗 |

场景进一步覆盖 18 条单跳、5 条单库多证据、4 条计算/条件推理、3 条对抗规则、6 条跨库、
7 条建单和 7 条无答案案例。案例定义见 [cases.json](./cases.json)，语料与知识库定义见
[manifest.json](./manifest.json)。

## 为什么不直接写数据库 ID

知识库 ID、文档 ID 和 Chunk ID 都由部署环境产生，不能作为可移植的黄金标注。案例先记录：

- `expectedKnowledgeBaseKeys`：稳定的逻辑知识库键；
- `expectedDocumentKeys`：稳定的逻辑文档键；
- `evidenceAnchors`：语料中的唯一证据编号，例如 `POL-WORK-01`。

导入工具会上传并摄取文档，再通过管理端 Chunk 浏览接口把这些逻辑标注解析为真实
`expectedKnowledgeBaseIds`、`expectedSourceDocIds` 和 `expectedChunkIds`。只有全部证据唯一命中后，
案例才会以 `enabled=true`、`reviewStatus=READY` 写入系统。

## 1. 离线校验

只依赖 Python 标准库：

```powershell
python benchmark\golden-dataset-v1\dataset_tool.py validate
```

校验内容包括：

- 恰好 50 条案例，ID 为 `G001`～`G050` 且问题不重复；
- 路由分布固定为 36/7/7，跨库案例固定为 6 条；
- LOCAL_KB 案例的知识库、文档、证据归属完全一致；
- 建单和无答案案例不携带检索真值；
- 每个证据编号全局唯一；
- 每个 TXT 事实段落为 50～100 字，适配当前 `forText()` 的 100 字 Chunk 和质量过滤规则。

## 2. 导入前提

1. 已应用 `rag-evaluation-system.sql` 和 `rag-evaluation-multi-kb-routing.sql`。
2. 文档摄取 Worker、PgVector 和 Elasticsearch 均可用。
3. Elasticsearch 必须启用，因为导入工具通过 `/rag-evaluation/documents/{id}/chunks`
   解析证据编号；关闭 ES 时不会猜测 Chunk ID。
4. 使用管理员 JWT，直接放在 `Authorization` 请求头中。
5. 推荐使用独立的评估 MySQL、PgVector 表和 Elasticsearch 索引，库中只启用本数据集的两个知识库。

第 5 点用于真正忽略系统现有知识库。若在业务数据库中直接导入，Router 仍能看到其他已启用知识库，
多库 exact-match 会受到目录噪声影响。

## 3. 一键导入

安装 `requests`（`rag_eval_worker/requirements.txt` 已包含）并启动后端：

```powershell
$env:RAG_EVAL_ADMIN_TOKEN = "<admin-jwt>"
$env:RAG_EVAL_BACKEND_URL = "http://localhost:8080"
python benchmark\golden-dataset-v1\dataset_tool.py apply
```

如果通过前端开发代理访问，可把地址设为 `http://localhost:5173/api`。常用参数：

```powershell
python benchmark\golden-dataset-v1\dataset_tool.py apply `
  --ingest-timeout 1200 `
  --poll-interval 2 `
  --output resolved-dataset.json
```

导入过程会：

1. 创建或复用两个版本化知识库；
2. 上传并摄取 8 份语料；
3. 等待所有文档进入 `ready`；
4. 将 38 个被引用证据编号唯一解析为真实 Chunk ID；
5. 创建或复用 `enterprise-policy-it-golden-50` v1 数据集；
6. 按 `Gxxx` 标签幂等创建或更新 50 条 READY 案例；
7. 生成包含文件 SHA-256 和全部 ID 映射的 `resolved-dataset.json` 审计快照。

`resolved-dataset*.json` 含环境相关数据库 ID，默认不纳入 Git。

## 4. 首轮实验建议

先固定模型、Prompt、语料版本和裁判配置，依次运行：

1. `VECTOR_ONLY`：建立向量召回基线；
2. `BM25_ONLY`：观察证据编号之外的关键词/规则查询表现；
3. `HYBRID_RRF`：验证混合召回收益；
4. `HYBRID_RERANK`：验证重排对多证据和跨库案例的收益。

完整质量实验必须使用真实 Router、Embedding 和生成模型。`benchmark` profile 的固定 Router Mock
适合压测和故障注入，不适合衡量这 50 条案例的语义路由或回答质量。

重点单独报告：

- 全部 50 条的 `route_accuracy`；
- 36 条 LOCAL_KB 的检索和回答指标；
- 6 条 `multi-kb` 的知识库 exact-match、precision、recall；
- 7 条建单与 7 条无答案的分组准确率；
- 按 `difficulty`、`scenarioType` 和 `category` 的失败分布。

## 版本规则

v1 语料和案例一经作为实验基线使用后应保持不可变。任何事实、问题、答案或证据调整都应：

1. 修改知识库名、文档名和数据集版本为 v2；
2. 重新导入并保存新的解析快照；
3. 不与 v1 运行直接混用，A/B 对比时保持同一数据集版本。
