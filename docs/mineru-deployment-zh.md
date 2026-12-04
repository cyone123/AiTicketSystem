# MinerU 接入部署指南（精简版）

支持选择**自部署 MinerU 4.1 Tasks API** 或 **MinerU 官方在线精准解析 API v4**；PDF 使用所选服务，其他格式沿用原有解析器。

以下文件路径和命令均以项目根目录为起点。原有 MySQL、Redis、Elasticsearch 和模型服务应已正常运行。

## 1. 更新数据库和 ES

- 部署前依次执行 [基础迁移](../backend/src/main/resources/sql/mineru-pdf-parsing.sql) 和 [在线 API 迁移](../backend/src/main/resources/sql/mineru-official-api.sql)；已执行过的脚本不要重复执行。新版后端即使使用自部署服务或关闭 MinerU，也需要新增字段。
- 使用已有 ES 索引时，向 `PUT /实际索引名/_mapping` 提交 [映射文件](../backend/src/main/resources/elasticsearch/mineru-structure-mapping.json) 的 JSON 内容。新索引会自动包含这些字段。

## 2. 配置并启动后端

在启动后端的同一个 PowerShell 窗口设置公共配置：

```powershell
# 如已有 include 配置，请在原值后追加 mineru。
$env:SPRING_PROFILES_INCLUDE = 'mineru'
$env:MINERU_ENABLED = 'true'
$env:MINERU_ARTIFACT_ROOT = 'D:\AiTicketSystem\data\parsing-artifacts'
```

**自部署模式（默认）：**

```powershell
$env:MINERU_PROVIDER = 'self-hosted'
$env:MINERU_BASE_URL = 'http://你的MinerU地址:8000'
$env:MINERU_SERVICE_VERSION = '4.1.0-deployment-1'
# 服务启用鉴权时，另行设置 MINERU_API_KEY。
```

**官方在线模式：**会将 PDF 上传至 MinerU 官方服务，需先在 [官网](https://mineru.net/doc/docs/index.html) 申请 Token。

```powershell
$env:MINERU_PROVIDER = 'official'
$env:MINERU_BASE_URL = 'https://mineru.net'
$env:MINERU_API_KEY = '替换为官网申请的Token' # 只填 Token，不加 Bearer 前缀
$env:MINERU_OFFICIAL_MODEL_VERSION = 'vlm' # 可选 pipeline
$env:MINERU_SERVICE_VERSION = 'official-v4-1'
```

二选一配置完成后启动：

```powershell
mvn -f backend/pom.xml spring-boot:run
```

服务地址均填根地址，**不要追加 `/v1` 或 `/api/v4`**；官方模式留空时默认 `https://mineru.net`，切换时请替换旧的自部署地址。现有业务 profile 保持原配置。

自部署默认 `standard`、自动 OCR，要求完整 `docvortex.middle` 2.0 结果包；官方默认 `vlm`、中文、表格/公式识别开启，接收 `full.md` 与 `*_content_list.json` 结果包。在线语言、强制 OCR 可用 `MINERU_OFFICIAL_LANGUAGE`（默认 `ch`）、`MINERU_OFFICIAL_OCR`（默认 `false`）配置。

两种模式均解析完整 PDF，每 2 秒查询一次，单次请求超时 120 秒，每次入库尝试最多等待 30 分钟。在线模式采用精准解析 API，不使用仅返回 Markdown 的 Agent 轻量接口。

多个后端实例需要共享持久化的解析产物目录。本地存储的原文件也需要共享上传目录，MinIO 中的原文件由各实例从同一服务读取。配置方式见 [知识库原文件存储](../README.md#知识库原文件存储)。升级服务或模型后，应更新 `MINERU_SERVICE_VERSION`，避免复用旧产物。

## 3. 检查是否接入成功

1. 上传 PDF 并触发入库，确认任务最终成功。
2. 日志应出现 `MinerU parsing completed`；复用产物时出现 `MinerU artifact cache hit` 或 `MinerU artifact reused from prior job`。
3. 用文档中的具体问题测试问答，检查表格数值和扫描件文字是否可检索。可先使用 [验收样本](../benchmark/ingestion/corpus/mineru-pdf-acceptance/acceptance.json)，其中记录了问题、预期答案和页码。

MinerU 已启用时，解析失败会进入任务重试，不会自动改用 PDFBox。现有文档不会自动重建，需要重新触发入库才会使用新解析器。

## 4. 回退

设置 `$env:MINERU_ENABLED = 'false'` 并重启后端，后续 PDF 入库恢复使用 PDFBox；保留数据库新增字段、ES 映射和已发布索引。

**验收状态：**本地自动化测试已通过；真实 MinerU 服务联调、解析质量和性能仍需在部署环境验证。恢复机制、产物清理及详细验收步骤见 [完整说明](mineru-pdf-parsing.md)。
