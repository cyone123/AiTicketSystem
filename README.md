# 数据库表设计

 我会按照**核心功能模块**来设计表：知识库、工单、向量检索、模型调用日志、权限管理等。

#  一、核心目标回顾

- **基于企业知识库的智能问答**
- **能够帮员工快速解决工单问题（FAQ + 文档 + 历史工单）**
- **工单自动分类、自动推荐回答**
- **自动生成回复草稿，可人工确认后发送**

因此数据库要支持：

1. **知识文档管理**
2. **工单管理**
3. **向量检索（与向量库结合）**
4. **AI 调用日志审计**
5. **用户与权限**

------

#  二、数据库整体 ER 图（文字版）

```
User ───< Ticket >─── Ticket_Reply
   │                     │
   └──< Model_Call_Log   └──< AI_Suggested_Reply

Knowledge_Document ───< Knowledge_Chunk
Knowledge_Chunk ───< Vector_Embeddings
```

------

#  三、数据库表结构设计（MySQL）

## 1. 用户与权限

### **user**

| 字段         | 类型                 | 说明     |
| ------------ | -------------------- | -------- |
| id           | bigint PK            | 用户 ID  |
| username     | varchar(50)          | 登录名   |
| password     | varchar(255)         | 密码哈希 |
| role         | enum('user','admin') | 权限角色 |
| created_time | datetime             | 注册时间 |

------

## 2. 知识库（FAQ、规章制度、PPT、文档拆分）

### **knowledge_document（文档元信息）**

| 字段         | 类型         | 说明                 |
| ------------ | ------------ | -------------------- |
| id           | int PK       |                      |
| title        | varchar(255) | 文档名称             |
| url          | varchar(255) | 文档存储位置（可选） |
| created_time | datetime     |                      |

------

## 3. 工单系统（员工提交问题）

### **ticket（工单表）**

| 字段         | 类型                 | 说明                                  |
| ------------ | -------------------- | ------------------------------------- |
| id           | bigint PK            |                                       |
| title        | varchar(255)         | 工单标题                              |
| content      | text                 | 工单内容                              |
| user_id      | bigint FK -> user.id | 提单人                                |
| status       | int                  | 状态(1：待处理，2：处理中，3：已完成) |
| category     | varchar(100)         | 自动分类或人工分类                    |
| ai_suggested | tinyint              | 是否使用过 AI 生成建议                |
| created_at   | datetime             |                                       |
| updated_at   | datetime             |                                       |

------

### **6. ticket_reply（工单回复记录）**

支持 AI + 人工 + 多轮回复。

| 字段         | 类型      | 说明     |
| ------------ | --------- | -------- |
| id           | bigint PK |          |
| ticket_id    | bigint FK |          |
| user_id      | bigint FK |          |
| reply_text   | text      | 回复内容 |
| created_time | datetime  |          |

------

## 4. 模型调用日志（审计）

### **8. model_call_log（AI 使用记录）**

对于企业来说非常重要，用于审计和监控。

| 字段         | 类型        | 说明 |
| ------------ | ----------- | ---- |
| id           | bigint PK   |      |
| user_id      | bigint FK   |      |
| model_name   | varchar(50) |      |
| input_text   | longtext    |      |
| output_text  | longtext    |      |
| tokens_used  | int         |      |
| created_time | datetime    |      |

------

#  四、可选扩展（你可以按实习难度选择做或不做）

## **9. faq（常见问题）**

也可以直接放 knowledge_document → source=FAQ

## **10. ticket_label（多标签分类）**

## **11. file_upload（附件表）**

用于工单上传截图

------

#  五、推荐你作为实习生的最小可交付版本（MVP）

你只需实现以下表即可：

### ✔ 必做（4 张）

1. **document**
2. **ticket**
3. **ai_suggested_reply**

### ✔ 可选（按时间做）

1. **ticket_reply**
2. **vector_embeddings（外部向量库）**

这样你的项目就能跑：

- 文档导入 → 切片 → 召回 → AI 生成回答
- 工单提交 → AI 推荐回复 → 人工确认



# 项目目录结构

下面给你设计一个**企业智能工单问答系统（AI+知识库）Spring Boot 后端项目的最佳实践目录结构**。
 非常适合作为实习生项目展示 —— 结构清晰、模块边界清楚、体现工程能力与可维护性。

------

# **一. Spring Boot 后端项目目录结构（推荐结构）**

假设项目名：**smart-ticket-ai**

```
smart-ticket-ai
├── pom.xml
├── src
│   ├── main
│   │   ├── java
│   │   │   └── com.company.smartticket
│   │   │       ├── SmartTicketApplication.java
│   │   │
│   │   │       ├── config/                # 配置类（CORS、JWT、安全、模型配置）
│   │   │       ├── controller/            # 接口入口层（REST API）
│   │   │       ├── dto/                   # 请求/响应 DTO
│   │   │       ├── entity/                # 实体类（与数据库映射）
│   │   │       ├── enums/                 # 枚举类
│   │   │       ├── exception/             # 全局异常处理、自定义异常
│   │   │       ├── interceptor/           # 拦截器（如 Token 校验）
│   │   │       ├── mapper/                # MyBatis / MyBatis-Plus Mapper
│   │   │       ├── service/               # 业务接口
│   │   │       │   └── impl/              # 业务实现类
│   │   │       ├── util/                  # 工具类（JWT、文件处理、文本切分）
│   │   │       ├── ai/                    # ⭐AI 模块（大模型、embedding、RAG）
│   │   │       │   ├── embedding/         # 向量生成器（OpenAI / Qwen / Ollama）
│   │   │       │   ├── llm/               # 大模型调用（LLM）
│   │   │       │   ├── retriever/         # 向量检索器（Milvus、Chroma）
│   │   │       │   ├── pipeline/          # RAG pipeline（检索 + 生成）
│   │   │       │   └── model/             # AI 数据模型（如 ChunkEmbedding）
│   │   │       ├── storage/               # 文件存储模块（本地 / Minio）
│   │   │       └── security/              # Spring Security + JWT
│   │   │
│   │   └── resources
│   │       ├── application.yml            # 配置文件
│   │       ├── mapper/                    # Mapper.xml 文件（如果使用 MyBatis）
│   │       └── schema.sql                 # 初始化数据库
│   │
│   └── test/java/com.company.smartticket/ # 单元测试目录
│
└── README.md
```

------

# **二. 目录关键部分说明（简要解说）**

## controller/（接口层）

```
controller/
    AuthController.java
    TicketController.java
    AiController.java
    KnowledgeController.java
    VectorController.java
    AdminController.java
```

你简历里会重点展示这里的 API 设计。

------

## service/（业务逻辑层）

```
service/
    AuthService.java
    TicketService.java
    AiService.java
    KnowledgeService.java
    VectorService.java
```

实现类放在 service/impl 中。

------

## ai/（核心 AI 模块 内容亮点 ⭐）

为了让面试官觉得你“有 AI 应用能力 + 工程能力”，我把 AI 部分拆成清晰子模块：

```
ai/
  embedding/
      EmbeddingClient.java            # Embedding 的统一接口
      OpenAIEmbeddingClient.java
      QwenEmbeddingClient.java
      LocalOllamaEmbeddingClient.java

  llm/
      LlmClient.java                  # LLM 调用统一接口
      OpenAiLlmClient.java
      QwenLlmClient.java

  retriever/
      VectorStore.java                # 向量存储接口
      MilvusVectorStore.java
      ChromaVectorStore.java

  pipeline/
      RagPipeline.java                # 检索 → 重排序 → 生成
      PromptTemplate.java             # 提示词模版
```

该结构一看就懂：
 **专业、工程化、模块解耦、可扩展**。

你讲项目时能直接说：

> “我对 AI 能力做了抽象层封装，使系统可以通过 SPI 的方式切换不同的 LLM 和向量库。”

会给面试官很强印象。

------

## util/（工具类）

例如：

```
util/
   JwtUtil.java
   TextSplitter.java         # 文本分片工具（你的知识库构建核心）
   FileUtil.java
```

特别是 TextSplitter 你可以写一个简单实现（按字数切块、按换行切块等）。

------

## entity/（数据库实体）

如：

```
entity/
    User.java
    Ticket.java
    TicketReply.java
    Document.java
    Chunk.java
    EmbeddingVector.java
    LlmCallLog.java
```

可搭配 MyBatis-Plus 简化开发。

------

##  config/

如：

```
config/
    OpenAiConfig.java
    CORSConfig.java
    SecurityConfig.java
    MilvusConfig.java
    SwaggerConfig.java
```

------

# **三. 核心代码文件示例（让你简历更亮）**

下面是你项目中的亮点文件（你可以放 GitHub）：

- `ai/pipeline/RagPipeline.java`
- `ai/embedding/OpenAIEmbeddingClient.java`
- `controller/AiController.java`
- `service/impl/KnowledgeServiceImpl.java`
- `util/TextSplitter.java`
- `config/SecurityConfig.java`

面试官看到这些，会非常清楚你“真的做过 AI 应用”。



# 接口设计


##  **工单基础功能（核心业务）**

- 创建工单
- 查看工单详情
- 查询工单列表
- 修改工单信息
- 工单状态流转（提交 → 处理中 → 已完成 → 已关闭）
- 添加工单评论 / 记录
- 工单分配（自动/手动

## 4. 工单接口（Ticket）

### 4.1 创建工单

**POST /api/tickets**

```
{
  "title": "VPN 无法连接",
  "description": "我在公司外访问 VPN 提示认证失败",
  "category": ""
}
```

**Response**

```
{
  "code": 0,
  "data": { "ticket_id": 501 }
}
```

------

### 4.2 获取工单详情

**GET /api/tickets/{id}**

**Response**

```
{
  "code": 0,
  "data": {
    "id": 501,
    "title": "VPN 无法连接",
    "description": "...",
    "status": "open",
    "ai_suggested": true
  }
}
```

------

### 4.3 获取用户工单列表

**GET /api/tickets?status=open&page=1&size=20**

------

### 4.4 工单添加人工回复

**POST /api/tickets/{id}/reply**

```
{
  "reply_text": "您可以尝试重置 VPN 密码...",
  "reply_type": "human"
}
```

------

### 4.5 工单关闭

**POST /api/tickets/{id}/close**