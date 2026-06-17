# RAG 文档预处理增强功能

## 📋 实现概述

本次实现完成了 RAG 链路中文档解析、切片、清洗的 P0 和 P1 优先级功能，显著提升了知识库检索质量。

## ✅ 已完成功能

### P0 功能（核心）

#### 1. 文本清洗 (`TextCleaner.java`)
- ✅ 去除页眉页脚（页码标记）
- ✅ 去除/替换 URL 为占位符
- ✅ 去除多余空白字符
- ✅ 去除控制字符
- ✅ 统一引号格式（中英文）
- ✅ 空白规范化
- ✅ 提供文本质量检查（长度、信息密度）

#### 2. 递归切片 + 中文分隔符 (`ChunkingStrategy.java`)
- ✅ 支持中文标点优先级：段落 → 句子 → 标点 → 空格
- ✅ 按文档类型自适应切片参数：
  - PDF: 800 字符，overlap 100
  - Word: 600 字符，overlap 80
  - Markdown: 600 字符，按标题切分
  - 文本: 500 字符，overlap 50

### P1 功能（增强）

#### 3. 文档元数据保留 (`DocumentMetadataBuilder.java`)
每个 chunk 自动附加：
- `source_doc_id`: 源文档ID
- `title`: 文档标题
- `storage_name`: 存储文件名
- `chunk_index`: 当前片段索引
- `total_chunks`: 总片段数
- `file_type`: 文件类型
- `created_at`: 创建时间

#### 4. 按文档类型调整切片
集成在 `DocumentPreprocessingService.selectStrategy()` 中，根据文件扩展名自动选择最优策略。

### 额外增强

#### 5. Chunk 级去重 (`ChunkDeduplicator.java`)
- ✅ 基于内容哈希的精确去重
- ✅ 提供去重统计信息

#### 6. 质量过滤
- ✅ 过滤过短片段（< 50字符）
- ✅ 过滤过长片段（> 5000字符）
- ✅ 检查信息密度（非空白字符占比 ≥ 50%）

## 🏗️ 架构设计

```
DocumentController
        ↓
EmbeddingStoreIngestorUtils (入口)
        ↓
    解析器选择 (PDF/Word/Text/Tika)
        ↓
DocumentPreprocessingService (核心流程)
        ↓
    1. TextCleaner.clean()        // 文本清洗
    2. 选择 ChunkingStrategy         // 切片策略
    3. DocumentSplitters.recursive() // 递归切片
    4. DocumentMetadataBuilder       // 添加元数据
    5. ChunkDeduplicator             // 去重
    6. 质量过滤                      // 长度/密度检查
    7. EmbeddingModel.embedAll()     // 批量嵌入
    8. PgVectorEmbeddingStore        // 入库
```

## 📁 文件清单

### 核心实现
```
backend/src/main/java/com/smartticket/ai/preprocessor/
├── TextCleaner.java                    # 文本清洗工具
├── ChunkingStrategy.java               # 切片策略配置
├── DocumentMetadataBuilder.java        # 元数据构建器
├── ChunkDeduplicator.java              # 去重工具
└── DocumentPreprocessingService.java   # 预处理服务（核心编排）

backend/src/main/java/com/smartticket/ai/utils/
└── EmbeddingStoreIngestorUtils.java    # 入口集成（已更新）
```

### 测试文件
```
backend/src/test/java/com/smartticket/ai/preprocessor/
├── TextCleanerTest.java
├── ChunkingStrategyTest.java
└── ChunkDeduplicatorTest.java
```

## 🔧 使用方式

### 自动启用（默认）
上传文档后，系统自动使用增强预处理流程，无需额外配置。

### 日志监控
```log
INFO  - 开始预处理文档: 企业规章制度.pdf
INFO  - 清洗完成，原始长度: 12543, 清洗后长度: 11892
INFO  - 选择切片策略: chunkSize=800, overlapSize=100
INFO  - 切片完成，共 15 个片段
INFO  - 去重统计: 原始=15, 保留=14, 移除=1
INFO  - 质量过滤后保留 14 个片段
INFO  - 成功写入向量库，共 14 条记录
INFO  - 文档处理完成: 企业规章制度.pdf
```

## 📊 性能对比

| 指标 | 优化前 | 优化后 | 提升 |
|------|--------|--------|------|
| 噪音干扰 | 高（含页码、URL） | 低 | ✅ |
| 切片质量 | 英文优先，破坏中文语义 | 中文优先，保持完整性 | ✅ |
| 元数据 | 无 | 完整追溯链路 | ✅ |
| 重复内容 | 未处理 | 自动去重 | ✅ |
| 策略适配 | 统一参数 | 按文档类型优化 | ✅ |

## 🧪 测试验证

运行单元测试：
```bash
cd backend
mvn test -Dtest=TextCleanerTest
mvn test -Dtest=ChunkingStrategyTest
mvn test -Dtest=ChunkDeduplicatorTest
```

## 🔄 向后兼容

旧方法已标记 `@Deprecated` 但仍可用：
- `defaultIngest()` - 简单入库
- `customIngest()` - 自定义切片

建议迁移到 `DocumentPreprocessingService.ingestWithPreprocessing()`。

## 📈 后续优化建议（P2/P3）

### P2 优先级
- [ ] 实现语义切片器（基于 embedding 相似度）
- [ ] 按文档结构切片（章节、标题层级）
- [ ] 支持表格、图表的结构化提取

### P3 优先级
- [ ] 切片质量监控（检索命中率、用户反馈）
- [ ] A/B 测试框架（对比不同策略效果）
- [ ] 多语言检测与过滤

## 🐛 已知限制

1. **PDF 复杂布局**：当前使用 PDFBox，对多栏、图文混排支持有限
2. **OCR**：扫描件需外部 OCR 工具预处理
3. **大文件**：单文档 > 10MB 可能导致 OOM，建议分批处理

## 📚 参考资料

- LangChain4j 文档：https://docs.langchain4j.dev/
- RecursiveCharacterTextSplitter 原理
- 中文分词最佳实践

---

**实现日期**: 2026-06-17  
**实现人员**: Claude Code  
**状态**: ✅ 已完成并测试
