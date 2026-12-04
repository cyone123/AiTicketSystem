# AiTicketSystem 智能工单问答系统

> 一个融合 **RAG 知识库问答、AI 流式对话、企业工单流转、模型管理与离线评估** 的开源项目。

AiTicketSystem 面向企业内部服务、校园服务台、IT 支持、知识库客服等场景。用户可以先通过 AI 助手基于企业知识库自助解决问题；当 AI 无法解决时，系统可以进入工单流程，由管理员进行分派、回复、转派、关闭等处理。管理员侧则提供知识库、模型、Prompt、会话、工单、统计与 RAG 评估能力，形成从知识沉淀到智能问答再到人工兜底的完整闭环。

## ✨ 项目亮点

- **完整业务闭环**：AI 问答无法解决时进入工单流程，兼顾自动化与人工服务。
- **混合 RAG 检索**：Elasticsearch kNN 向量检索 + BM25 关键词检索 + RRF 融合排序。
- **流式 AI 体验**：后端基于 Reactor 输出 `Flux<String>`，前端使用 `ReadableStream` 实时渲染。
- **多模型热加载**：支持 OpenAI-compatible 模型配置化接入，无需重启即可启停或新增模型。
- **可靠性设计**：按模型维度进行重试、熔断和默认模型降级，避免单个模型故障拖垮整体服务。
- **RAG 可观测与评估**：记录 RAG Trace，并通过 Python worker 执行离线评估与可选 RAGAS Judge 指标。

## 🧩 功能介绍

### AI 对话与 RAG

- 支持本地知识库问答与联网搜索两种模式。
- 基于 LangChain4j 构建 AI 对话主链路。
- Redis 持久化会话记忆，按 `userId:sessionId` 隔离上下文。
- 前端支持模型选择、联网搜索切换、AI 消息反馈和流式输出展示。
- 模型调用支持 token 统计、调用日志、错误追踪和自动降级。

### 知识库管理

- 管理员可创建、启用和停用多个知识库。上传 PDF、Word、TXT、Markdown 等文档时需选择一个已启用的知识库。
- 原文件默认保存在后端文件系统，也可配置为存入 MinIO。上传完成后可单独或批量提交异步入库任务，管理端会轮询任务阶段和进度。
- 文档入库流程包含解析、切片、文本清洗、chunk 去重、质量过滤和元数据保留。PDF 默认使用 PDFBox，可选用自部署或官方在线 MinerU 做结构化解析，保留章节、页码和表格等信息。详见 [MinerU 接入部署指南](docs/mineru-deployment-zh.md)。
- 文档 chunk 的文本、向量和元数据通过 Bulk 写入同一个 Elasticsearch 索引，写入成功并刷新索引后在 MySQL 发布文档版本。

### 混合检索链路

- 路由模型根据已启用的知识库目录选择一个或多个相关知识库。需要人工处理或问题与目录无关时，跳过知识库检索。
- Elasticsearch kNN 用于语义向量召回。
- Elasticsearch BM25 用于关键词精确召回。
- 两路召回均限定在所选知识库内，仅保留已发布版本的 chunk。
- RRF 将多路召回结果融合为统一候选集。
- 可选 Cohere ReRanker 对候选 chunk 进行重排序。
- BM25 查询单独失败时，混合模式可继续使用向量召回。Elasticsearch 整体不可用时，两路知识库检索都会受影响。

### 工单状态机

工单流转由 `TicketWorkflowService` 统一管理，不直接从控制器修改状态。当前支持：

- `NEW`：待受理
- `ASSIGNED`：已分派
- `IN_PROGRESS`：处理中
- `CLOSED`：已关闭
- `CANCELLED`：已取消

支持的动作包括：

- 创建工单
- 分派 / 转派
- 回复
- 关闭
- 取消

系统会记录状态历史，并使用乐观锁避免并发流转冲突。

### RAG Trace 与离线评估

- 在线问答和评估调用都会收集 RAG Trace。
- Trace 记录路由决策、所选知识库、Vector 命中、BM25 命中、融合结果、最终 chunk、token 用量、延迟和错误信息。
- 管理端支持将线上 Trace 转为评估样例草稿，并从知识库文档和 chunk 中选择评估基准。
- 管理端创建运行时冻结 Prompt。后端记录检索配置和知识库目录快照。Worker 领取待执行运行后按样例调用后端评估并回传结果，后端校验每次请求使用的 Prompt 快照。
- 内置确定性指标包括 `hit_at_k`、`recall_at_k`、`mrr`、`ndcg`、`context_precision`、`context_recall`、`route_accuracy`，以及知识库选择的精确匹配率、精确率、召回率、过选率和漏选率。结果也记录 `latency_ms` 和 `token_usage`。样例缺少相应基准时，该组指标留空，结果标记基准缺失。
- 可选接入 RAGAS，计算 `faithfulness`、`answer_correctness`、`ragas_context_recall` 等 Judge 指标；Judge 调用失败时不产出伪分数，错误以 `RAGAS_ERROR: ` 前缀写入结果 `errorMessage` 并强制 `passFlag=false`。

完整流程见 [RAG 评估指南](docs/rag-evaluation-guide.md)。

### 管理端能力

- 知识库管理
- 工单管理
- 会话管理
- 数据统计
- 模型管理
- Prompt 管理
- RAG 评估管理

## 🏗️ 系统架构

```mermaid
flowchart LR
    User["用户 / 管理员"] --> Frontend["Vue 3 + Element Plus"]
    Frontend --> Backend["Spring Boot API"]

    Backend --> Auth["JWT 认证"]
    Backend --> Ticket["工单状态机"]
    Backend --> Chat["AI 对话编排"]
    Backend --> EvalAPI["RAG 评估 API"]

    Chat --> Memory["Redis 会话记忆"]
    Chat --> ModelFactory["模型工厂"]
    ModelFactory --> LLM["OpenAI-compatible LLM"]

    Chat --> RAG["多知识库路由"]
    RAG --> Vector["kNN 向量召回"]
    RAG --> BM25["BM25 关键词召回"]
    Vector --> RRF["RRF 融合 / ReRanker"]
    BM25 --> RRF

    Backend --> Ingest["异步文档入库"]
    Ingest --> Files["原文件存储（本地或 MinIO）"]
    Ingest --> MinerU["可选 MinerU PDF 解析"]
    Ingest --> ES["Elasticsearch chunk 索引"]
    Vector --> ES
    BM25 --> ES
    Backend --> MySQL["MySQL 业务数据"]

    Worker["Python 评估 Worker"] --> EvalAPI
    Worker --> RAGAS["可选 RAGAS Judge"]
```

## 🛠️ 技术栈

### 后端

- Java 21
- Spring Boot 3.5.6
- LangChain4j 1.8.0-beta15
- Reactor
- MyBatis-Plus
- MySQL
- Redis
- Elasticsearch 9.4.2
- MinIO（仅在使用 MinIO 存储知识库原文件时需要）
- Resilience4j
- JWT
- Knife4j / OpenAPI

### 前端

- Vue 3
- Vite
- Element Plus
- Pinia
- Vue Router
- Axios
- ECharts

### RAG 评估 Worker

- Python
- requests
- pytest
- RAGAS
- OpenAI-compatible Judge / Embedding Client

## 📁 目录结构

```text
AiTicketSystem/
├─ backend/                 # Spring Boot 后端
│  ├─ src/main/java/com/smartticket/
│  │  ├─ ai/                # RAG、模型调用、会话记忆、Trace、检索
│  │  ├─ controller/        # REST 控制器
│  │  ├─ service/           # 业务服务与工单工作流
│  │  ├─ mapper/            # MyBatis Mapper
│  │  ├─ entity/            # 数据库实体
│  │  ├─ dto/               # 请求 DTO
│  │  └─ vo/                # 响应 VO
│  └─ src/main/resources/
│     ├─ mapper/            # MyBatis XML
│     └─ sql/               # MySQL 初始化和可选评估样例
├─ frontend/                # Vue 3 前端
│  └─ src/
│     ├─ apis/              # API 封装
│     ├─ router/            # 路由
│     ├─ stores/            # Pinia 状态管理
│     └─ views/             # 用户端与管理端页面
├─ rag_eval_worker/         # Python RAG 评估 Worker
│  ├─ rag_eval_worker/
│  └─ tests/
├─ benchmark/              # Locust 压测、入库实验、评估数据集
├─ docs/                    # 项目文档
├─ openspec/                # OpenSpec 变更记录与规格说明
└─ AGENTS.md                # 仓库协作说明
```

[RAG 评估指南](docs/rag-evaluation-guide.md) · [Benchmark 指南](benchmark/README.md)

## 🚀 快速开始

### 1. 环境要求

完整运行系统前，请先安装：

- JDK 21
- Maven
- Node.js `^20.19.0` 或 `>=22.12.0`
- Python 3.10+（运行评估 Worker 或基准实验时需要）
- MySQL 8.x
- Redis
- Elasticsearch 9.4.2

### 2. 克隆项目

```bash
git clone <your-repo-url>
cd AiTicketSystem
```

### 3. 准备配置文件

```bash
cp backend/src/main/resources/application.yaml.example backend/src/main/resources/application.yaml
```

需要重点配置：

- MySQL 连接信息
- Redis 连接信息
- 知识库原文件存储。按下节选择本地或 MinIO，并配置 `UPLOAD_TEMP_DIR`
- 默认大模型和 Embedding 的 API Key、Base URL 与模型名
- Elasticsearch 地址、索引、分词器和向量维度。选用 `smartcn` 时需安装同版本 `analysis-smartcn` 插件。详见 [混合检索部署说明](docs/rag-hybrid-retrieval-deployment.md)
- Cohere ReRanker 配置，启用重排序时需要
- RAG 评估 Worker Token，须与后端 `rag.evaluation.worker.token` 一致
- 可选的 PDF 解析服务，启用步骤见 [MinerU 接入部署指南](docs/mineru-deployment-zh.md)

#### 知识库原文件存储

默认使用本地存储（`DOCUMENT_STORAGE_BACKEND=local`）。将 `UPLOAD_TEMP_DIR` 指向已创建、可写的持久化目录。多实例部署时，处理本地文档的实例需要看到同一份目录内容。

使用 MinIO 时，先创建一个私有 bucket，并为后端账号授予该 bucket 的 `s3:GetBucketLocation` 和对象的 `s3:PutObject`、`s3:GetObject`、`s3:DeleteObject` 权限。启用分段上传时也应允许 `s3:AbortMultipartUpload`。已有部署请先把配置模板中的 `document.storage` 段合并到 `application.yaml`，再在后端进程中配置以下变量。例如在 PowerShell 中运行：

```powershell
$env:DOCUMENT_STORAGE_BACKEND = 'minio'
$env:MINIO_ENDPOINT = 'http://localhost:9000'
$env:MINIO_BUCKET = 'smartticket-documents'
$env:MINIO_ACCESS_KEY = '<后端服务账号的 Access Key>'
$env:MINIO_SECRET_KEY = '<后端服务账号的 Secret Key>'
$env:UPLOAD_TEMP_DIR = 'D:\AiTicketSystem\data\upload'
New-Item -ItemType Directory -Path $env:UPLOAD_TEMP_DIR -Force | Out-Null
```

`MINIO_ENDPOINT` 填后端可访问的 S3 API 地址。在 MinIO 模式下，`UPLOAD_TEMP_DIR` 仍用于处理 HTTP 文件上传。入库任务将原文件下载到 JVM 临时目录，解析完成后清理临时文件。MinerU 解析产物仍使用 `MINERU_ARTIFACT_ROOT`（默认位于上传目录下），多实例使用 MinerU 时应共享此产物目录。文本分块和向量继续写入 Elasticsearch。

切换存储后端只影响新上传的文件，无需执行数据库迁移。已有本地文档继续从原上传目录读取，已有 MinIO 文档根据记录的 bucket 和对象键访问。切回本地时，如果还需要重新入库或删除 MinIO 文档，请保留原 MinIO 连接配置。管理端删除文档时会一并删除原文件。

### 4. 初始化数据库

新部署使用 [init.sql](backend/src/main/resources/sql/init.sql) 一次性创建当前后端所需的 17 张 MySQL 表，包含文档入库和 MinerU、工单状态机、RAG 评估和链路追踪。脚本会插入一条启用的默认系统 Prompt。

在项目根目录打开 MySQL 客户端（`mysql -h 127.0.0.1 -u root -p`），选择一个空数据库并导入脚本：

```sql
CREATE DATABASE IF NOT EXISTS ai_project CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ai_project;
SOURCE backend/src/main/resources/sql/init.sql;
```

脚本没有预设管理员账号。启动后端和前端后，先通过注册页创建账号，再由数据库管理员在应用数据库里执行下面的语句，替换为实际用户名。重新登录后即可进入管理端创建知识库。

```sql
UPDATE `user` SET role = 'admin' WHERE username = '替换为已注册的用户名';
```

需要示例评估数据时，可选导入 [rag-evaluation-seed.sql](backend/src/main/resources/sql/rag-evaluation-seed.sql)。示例中的文档和分块引用需按实际知识库校准。

### 5. 启动后端

```bash
cd backend
mvn spring-boot:run
```

默认地址：

```text
http://localhost:8080
```

项目集成 Knife4j / OpenAPI，示例配置扫描 `com.smartticket.controller`，路径过滤为 `/api/**`。后端业务路由使用 `/chat`、`/document/**` 等无前缀路径，本地生成业务接口文档时可将 `springdoc.paths-to-match` 改为 `/**`。获取 OpenAPI JSON 的 `/v3/api-docs` 接口也受 JWT 拦截规则约束。

### 6. 启动前端

在项目根目录另开终端：

```bash
cd frontend
npm install
npm run dev
```

Vite 会将 `/api` 请求代理到 `http://localhost:8080`，并移除 `/api` 前缀。

### 7. 启动 RAG 评估 Worker

管理端创建的评估运行先进入待领取状态，由 Python Worker 执行。从项目根目录进入 Worker 目录，在同一个 PowerShell 窗口安装依赖并设置环境变量：

```powershell
cd rag_eval_worker
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
$env:RAG_EVAL_BACKEND_URL = 'http://localhost:8080'
$env:RAG_EVAL_WORKER_TOKEN = '<same-as-backend-token>'
$env:RAG_EVAL_ENABLE_RAGAS = 'false'
.\.venv\Scripts\python.exe -m rag_eval_worker.worker --once
```

`--once` 最多领取并执行一次运行，去掉该参数会依次处理待办运行，队列为空或某次运行失败时退出。这个示例仅计算确定性指标。如需加入 Judge 指标，启动前设 `RAG_EVAL_ENABLE_RAGAS=true`，并按 [Worker 配置说明](rag_eval_worker/README.md#configuration) 配置 `RAGAS_JUDGE_*` 和 `RAGAS_EMBEDDING_*`。

## 📌 常用命令

### 后端

```bash
cd backend
mvn spring-boot:run
mvn clean package
mvn test
mvn test -Dtest=TicketWorkflowServiceTest
```

### 前端

```bash
cd frontend
npm install
npm run dev
npm run build
npm run lint
```

### RAG 评估 Worker

从项目根目录执行，复用快速开始创建的虚拟环境：

```powershell
cd rag_eval_worker
.\.venv\Scripts\python.exe -m rag_eval_worker.worker
```

在同一目录生成评估对比报告：

```powershell
.\.venv\Scripts\python.exe -m rag_eval_worker.report --baseline baseline.json --candidate candidate.json --output report.json
```

### Benchmark

`benchmark` profile 提供隔离的测试资源和可配置的模拟模型。启动、运行 Locust 和文档入库实验的步骤见 [Benchmark 指南](benchmark/README.md)。评估数据集见 [黄金数据集 v2](benchmark/golden-dataset-v2/README.md)。

## 🔐 认证与接口

业务接口在 `Authorization` 请求头中接收 JWT，知识库和评估管理等接口还会校验管理员身份。以下路径为后端实际路径。

公开接口：

- `POST /user/login`
- `POST /user/register`

代表性 JWT 接口：

- `GET /chat`
- `GET /chat/webSearch`
- `POST /ticket/new`
- `POST /ticket/{ticketId}/assign`
- `POST /ticket/{ticketId}/reply`
- `GET /knowledge-base`
- `POST /document/upload`
- `POST /document/ingest/batch`
- `GET /document/ingest/job`
- `GET /modelConfig`
- `PUT /prompt`
- `POST /rag-evaluation/runs`

评估 Worker 使用独立的 `X-RAG-EVAL-WORKER-TOKEN` 请求头访问 `/rag-evaluation/worker/**`，例如 `POST /rag-evaluation/worker/runs/claim`。

## ⚙️ 配置说明

### 模型提供商

当前模型工厂支持 OpenAI-compatible 协议的模型类型：

- `openai`
- `deepseek`
- `qwen`

默认模型从 `application.yaml` 加载，模板默认使用 `qwen-plus`。选用的模型在开始输出前耗尽重试或熔断时，可降级到默认模型。管理端新增、启用、停用或删除模型时，会同步更新内存中的模型实例。

### 检索模式

- 本地知识库问答使用 `retrievalAugmentor`。
- 联网搜索问答使用 `webSearchRetrievalAugmentor`。
- `rag.hybrid.strategy` 支持 `HYBRID_RRF`（默认）、`VECTOR_ONLY`、`BM25_ONLY` 和 `HYBRID_RERANK`。重排模式需启用并配置 Cohere，重排失败时可按配置降级为 RRF 结果。
- 从旧索引布局切换后，可在管理端重新入库既有测试文档，使它们进入当前 Elasticsearch 索引。部署步骤见 [混合检索部署说明](docs/rag-hybrid-retrieval-deployment.md)。

### 工单状态机约束

新增代码不要直接更新 `ticket.status`。所有创建、分派、转派、回复、关闭和取消动作都应通过 `TicketWorkflowService`，确保状态校验、乐观锁和历史记录一致。

### 敏感信息

真实 API Key 和服务凭证应通过环境变量或未提交的本地配置提供。`application.yaml` 已被 Git 忽略，可提交的配置模板为 [application.yaml.example](backend/src/main/resources/application.yaml.example)。

## ✅ 测试

项目已覆盖部分关键业务和 RAG 模块测试：

- 工单状态机流转
- RRF 融合排序
- Elasticsearch kNN、BM25、Bulk 写入和 chunk 映射
- 文档预处理、切片、元数据和去重
- MinerU 协议适配、产物处理和结构化切片
- 多知识库路由与文档可见版本过滤
- RAG Trace 收集
- RAG 评估参数校验
- Python worker 指标计算、客户端逻辑和 RAGAS 配置

运行后端测试：

```bash
cd backend
mvn test
```

在项目根目录另开终端运行 Worker 测试：

```powershell
cd rag_eval_worker
.\.venv\Scripts\python.exe -m pytest -q
```

实验场景和指标口径见 [Benchmark 指南](benchmark/README.md)，历史的 [文档索引实验报告](docs/ingestion-benchmark-report.md) 包含迁移前的 pgvector 实验。

## 🗺️ 后续计划

- 提供 Docker Compose，一键启动本地基础设施。
- 在管理端展示模型熔断状态与调用健康度。

