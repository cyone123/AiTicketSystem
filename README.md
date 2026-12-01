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

- 支持上传 PDF、Word、TXT、Markdown 等文档。
- 文档入库流程包含文本清洗、按文件类型选择切片策略、中文优先级分隔符切分、chunk 去重、质量过滤和元数据保留。
- 文档 chunk 的文本、向量和元数据通过 Bulk 写入 Elasticsearch，索引刷新后发布文档版本。
- 上传文件由 MinIO 管理。

### 混合检索链路

- Elasticsearch kNN 用于语义向量召回。
- Elasticsearch BM25 用于关键词精确召回。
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
- Trace 记录路由决策、Vector 命中、BM25 命中、融合结果、最终 chunk、token 用量、延迟和错误信息。
- 管理端支持将线上 Trace 晋升为评估样例草稿。
- Python sidecar worker 可领取后端 pending run，逐条执行结构化评估并回传结果。
- 内置确定性指标：`hit_at_k`、`recall_at_k`、`mrr`、`ndcg`、`context_precision`、`context_recall`、`route_accuracy`、`latency_ms`、`token_usage`。样例缺少 `expectedChunkIds` / `expectedRoute` 基准时对应指标不产出（不再默认满分），并以 `retrieval_ground_truth_missing` / `route_ground_truth_missing` 标记提示。
- 可选接入 RAGAS，计算 `faithfulness`、`answer_correctness`、`ragas_context_recall` 等 Judge 指标；Judge 调用失败时不产出伪分数，错误以 `RAGAS_ERROR: ` 前缀写入结果 `errorMessage` 并强制 `passFlag=false`。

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

    Chat --> RAG["Retrieval Augmentor"]
    RAG --> Vector["Elasticsearch kNN"]
    RAG --> BM25["Elasticsearch BM25"]
    Vector --> RRF["RRF 融合 / ReRanker"]
    BM25 --> RRF

    Backend --> MinIO["MinIO 文档存储"]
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
- MinIO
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
│     └─ sql/               # 功能 SQL 脚本
├─ frontend/                # Vue 3 前端
│  └─ src/
│     ├─ apis/              # API 封装
│     ├─ router/            # 路由
│     ├─ stores/            # Pinia 状态管理
│     └─ views/             # 用户端与管理端页面
├─ rag_eval_worker/         # Python RAG 评估 Worker
│  ├─ rag_eval_worker/
│  └─ tests/
├─ docs/                    # 项目文档
├─ openspec/                # OpenSpec 变更记录与规格说明
└─ AGENTS.md                # 仓库协作说明
```

## 🚀 快速开始

### 1. 环境要求

完整运行系统前，请先安装：

- JDK 21
- Maven
- Node.js `^20.19.0` 或 `>=22.12.0`
- Python 3.10+
- MySQL 8.x
- Redis
- MinIO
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
- MinIO 文档存储配置
- 默认大模型 API Key、Base URL 与模型名
- Elasticsearch 地址、索引、分词器和向量维度，见 [混合检索部署说明](docs/rag-hybrid-retrieval-deployment.md)
- Cohere ReRanker 配置，启用重排序时需要
- RAG 评估 Worker Token

### 4. 初始化数据库

根据需要执行 `backend/src/main/resources/sql` 下的 SQL：

```text
backend/src/main/resources/sql/ticket-state-machine.sql
backend/src/main/resources/sql/rag-evaluation-system.sql
backend/src/main/resources/sql/rag-evaluation-seed.sql
```

说明：

- `ticket-state-machine.sql`：工单状态机相关字段与历史表。
- `rag-evaluation-system.sql`：RAG 评估数据集、运行、结果和 Trace 相关表。
- `rag-evaluation-seed.sql`：示例评估数据，生产环境不必执行。

### 5. 启动后端

```bash
cd backend
mvn spring-boot:run
```

默认地址：

```text
http://localhost:8080
```

项目集成 Knife4j / OpenAPI。启动后可通过接口文档查看后端 API，当前扫描包为 `com.smartticket.controller`，路径匹配为 `/api/**`。

### 6. 启动前端

```bash
cd frontend
npm install
npm run dev
```

Vite 会将 `/api` 请求代理到 `http://localhost:8080`，并移除 `/api` 前缀。

### 7. 启动 RAG 评估 Worker

管理端创建评估运行后，后端只会生成 pending run。实际评测需要启动 Python worker：

```bash
python -m venv .venv
.venv\Scripts\activate
pip install -r rag_eval_worker/requirements.txt
python -m rag_eval_worker.worker --once
```

常用环境变量示例：

```powershell
$env:RAG_EVAL_BACKEND_URL="http://localhost:8080"
$env:RAG_EVAL_WORKER_TOKEN="<same-as-backend-token>"
$env:RAG_EVAL_ENABLE_RAGAS="true"
$env:RAGAS_JUDGE_BASE_URL="<openai-compatible-base-url>"
$env:RAGAS_JUDGE_API_KEY="<judge-api-key>"
$env:RAGAS_JUDGE_MODEL="qwen-plus"
$env:RAGAS_EMBEDDING_BASE_URL="<openai-compatible-base-url>"
$env:RAGAS_EMBEDDING_API_KEY="<embedding-api-key>"
$env:RAGAS_EMBEDDING_MODEL="text-embedding-v4"
```

如果只需要确定性指标，可以关闭 RAGAS：

```powershell
$env:RAG_EVAL_ENABLE_RAGAS="false"
```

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

```bash
pip install -r rag_eval_worker/requirements.txt
python -m rag_eval_worker.worker --once
pytest rag_eval_worker/tests
```

生成评估对比报告：

```bash
python -m rag_eval_worker.report --baseline baseline.json --candidate candidate.json --output report.json
```

## 🔐 认证与接口

除登录和注册外，大多数后端接口都需要在 `Authorization` 请求头中携带 JWT。

公开接口：

- `POST /user/login`
- `POST /user/register`

代表性受保护接口：

- `GET /chat`
- `GET /chat/webSearch`
- `POST /ticket/new`
- `POST /ticket/{ticketId}/assign`
- `POST /ticket/{ticketId}/reply`
- `POST /document/upload`
- `GET /modelConfig`
- `PUT /prompt`
- `POST /rag-evaluation/runs`
- `POST /rag-evaluation/worker/runs/claim`

## ⚙️ 配置说明

### 模型提供商

当前模型工厂支持 OpenAI-compatible 协议的模型类型：

- `openai`
- `deepseek`
- `qwen`

默认模型从 `application.yaml` 加载，并作为降级兜底模型保留。管理端新增、启用、停用或删除模型时，会同步更新内存中的模型实例。

### 检索模式

- 本地知识库问答使用 `retrievalAugmentor`。
- 联网搜索问答使用 `webSearchRetrievalAugmentor`。
- 知识库检索默认使用 `HYBRID_RRF`。可通过 `rag.hybrid.strategy` 单独运行向量检索或 BM25。
- ReRanker 开启但调用失败时，可根据配置降级为 RRF 融合结果。

### 工单状态机约束

新增代码不要直接更新 `ticket.status`。所有创建、分派、转派、回复、关闭和取消动作都应通过 `TicketWorkflowService`，确保状态校验、乐观锁和历史记录一致。

### 敏感信息

本项目会连接大模型、搜索、重排序、数据库和对象存储服务。真实 API Key、数据库密码和对象存储凭证应通过环境变量或本地未提交配置文件提供。

## ✅ 测试

项目已覆盖部分关键业务和 RAG 模块测试：

- 工单状态机流转
- RRF 融合排序
- Elasticsearch kNN、BM25、Bulk 写入和 chunk 映射
- 文档预处理、切片、元数据和去重
- RAG Trace 收集
- RAG 评估参数校验
- Python worker 指标计算、客户端逻辑和 RAGAS 配置

运行后端测试：

```bash
cd backend
mvn test
```

运行 worker 测试：

```bash
pytest rag_eval_worker/tests
```

## 🗺️ 后续计划

- 提供 Docker Compose，一键启动本地基础设施。
- 补充完整初始化数据库脚本与迁移说明。
- 在管理端展示模型熔断状态与调用健康度。
- 增加更多 RAG benchmark 数据集和评估报告示例。

