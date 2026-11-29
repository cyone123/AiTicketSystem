# MinerU 接入部署指南（精简版）

适用于**已部署好的 MinerU 4.1 Tasks API 服务**。本文只说明本项目的接入配置；PDF 使用 MinerU，其他格式沿用原有解析器。

以下文件路径和命令均以项目根目录为起点。原有 MySQL、Redis、PgVector、Elasticsearch 和模型服务应已正常运行。

## 1. 更新数据库和 ES

- **先执行一次** [数据库迁移 SQL](../backend/src/main/resources/sql/mineru-pdf-parsing.sql)，再部署新版后端；即使暂不启用 MinerU，也要执行。不要重复执行。
- 使用已有 ES 索引时，向 `PUT /实际索引名/_mapping` 提交 [映射文件](../backend/src/main/resources/elasticsearch/mineru-structure-mapping.json) 的 JSON 内容。新索引会自动包含这些字段。

## 2. 配置并启动后端

在启动后端的同一个 PowerShell 窗口设置：

```powershell
# 加载 MinerU 配置；如已有 include 配置，请在原值后追加 mineru。
$env:SPRING_PROFILES_INCLUDE = 'mineru'
$env:MINERU_ENABLED = 'true'
$env:MINERU_BASE_URL = 'http://你的MinerU地址:8000'
$env:MINERU_SERVICE_VERSION = '4.1.0-deployment-1'
$env:MINERU_ARTIFACT_ROOT = 'D:\AiTicketSystem\data\parsing-artifacts'
# 服务启用鉴权时，另行设置 MINERU_API_KEY，值为服务密钥。

mvn -f backend/pom.xml spring-boot:run
```

`MINERU_BASE_URL` 填服务根地址，可包含反向代理前缀，**不要追加 `/v1`**。现有激活的业务 profile 保持原配置。

默认使用 `standard`、自动 OCR、完整文档；每 2 秒查询一次，单次请求超时 120 秒，每次入库尝试最多等待解析 30 分钟。服务必须能返回完整的 `docvortex.middle` 2.0 结果包。

原文件目录和解析产物目录都要持久化；多个后端实例需要共享这两处存储。升级 MinerU、模型权重或解析配置后，应更新 `MINERU_SERVICE_VERSION`，避免复用旧产物。

## 3. 检查是否接入成功

1. 上传 PDF 并触发入库，确认任务最终成功。
2. 日志应出现 `MinerU parsing completed`；复用产物时出现 `MinerU artifact cache hit` 或 `MinerU artifact reused from prior job`。
3. 用文档中的具体问题测试问答，检查表格数值和扫描件文字是否可检索。可先使用 [验收样本](../benchmark/ingestion/corpus/mineru-pdf-acceptance/acceptance.json)，其中记录了问题、预期答案和页码。

MinerU 已启用时，解析失败会进入任务重试，不会自动改用 PDFBox。现有文档不会自动重建，需要重新触发入库才会使用新解析器。

## 4. 回退

设置 `$env:MINERU_ENABLED = 'false'` 并重启后端，后续 PDF 入库恢复使用 PDFBox；保留数据库新增字段、ES 映射和已发布索引。

**验收状态：**本地自动化测试已通过；真实 MinerU 服务联调、解析质量和性能仍需在部署环境验证。恢复机制、产物清理及详细验收步骤见 [完整说明](mineru-pdf-parsing.md)。
