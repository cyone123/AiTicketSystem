# Elasticsearch 混合检索部署

AiTicketSystem 在 Elasticsearch 9.4.2 中用同一个索引存储 chunk 文本、向量和元数据。BM25 和 kNN 结果由应用层 RRF 融合，MySQL 管理文档的发布版本。

1. 启动 Elasticsearch，在 `rag.elasticsearch` 下配置 `base-url`。启用认证时设置 `username` 和 `password`。
2. 使用新索引名，默认为 `smartticket-rag-chunks-v2`。向量维度 `vector-dimensions` 默认为 1024，必须与实际 embedding 输出一致。使用 `smartcn` 时，ES 节点需安装同版本的 `analysis-smartcn` 插件。
3. 启动后端。首次入库或搜索时，应用会创建缺失的索引，映射包含 BM25 文本字段和采用余弦相似度的 HNSW 向量字段。已有开发测试文档如需搜索，可在管理端重新入库。
4. 观察一个入库任务完成，验证对应知识库的关键词召回、语义召回和引用。应用检查 Bulk 明细并刷新索引，然后才发布 MySQL 中的 `ready_ingest_version`。

## 检索策略

- `rag.hybrid.strategy=HYBRID_RRF` 默认启用两路召回和 RRF。
- `VECTOR_ONLY` 和 `BM25_ONLY` 可用于单路评估，两种策略都读取 Elasticsearch。
- `HYBRID_RERANK` 需要配置 `rag.reranker.enabled=true`、Cohere provider 和 API key。重排候选数由 `rag.hybrid.fusion-candidate-max-results` 控制，须大于等于 `rag.hybrid.final-max-results`。配置为 `DEGRADE` 时，重排失败后使用 RRF 结果。

本地已安装 `analysis-smartcn` 的 ES 实例可用于运行真实索引测试。测试创建并清理独立命名的索引。

```powershell
$env:AITICKET_ES_SMOKE_URL = 'http://localhost:9200'
mvn test -Dtest=ElasticsearchChunkIndexServiceTest
```
