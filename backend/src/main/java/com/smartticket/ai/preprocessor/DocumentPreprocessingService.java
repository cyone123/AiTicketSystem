package com.smartticket.ai.preprocessor;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.ai.parsing.ParsedDocument;
import com.smartticket.ai.parsing.StructuralDocumentChunker;
import com.smartticket.constant.DocumentIngestJobPhase;
import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;

/**
 * 增强的文档预处理服务
 * 整合清洗、切片、去重、元数据保留的完整流程
 */
@Slf4j
@Service
public class DocumentPreprocessingService {

    @Resource
    private TextCleaner textCleaner;

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private PgVectorEmbeddingStore embeddingStore;

    @Resource
    private ElasticsearchChunkIndexService elasticsearchChunkIndexService;

    @Resource
    @Qualifier("documentEmbeddingExecutor")
    private Executor embeddingExecutor;

    /**
     * 完整的文档预处理+入库流程
     * @param document LangChain4j Document对象
     * @param sourceDocument 数据库实体（用于元数据）
     */
    public void ingestWithPreprocessing(Document document, SourceDocument sourceDocument) {
        ingestWithPreprocessing(document, sourceDocument, IngestionRunContext.legacy());
    }

    public void ingestWithPreprocessing(Document document,
                                        SourceDocument sourceDocument,
                                        IngestionRunContext context) {
        IngestionRunContext safeContext = context == null ? IngestionRunContext.legacy() : context;
        long preprocessingStartedAt = System.nanoTime();
        List<TextSegment> qualitySegments;
        try {
            qualitySegments = preprocess(document, sourceDocument, safeContext);
        } finally {
            safeContext.getMetrics().recordPreprocessingDuration(System.nanoTime() - preprocessingStartedAt);
        }
        safeContext.getMetrics().setChunkCount(qualitySegments.size());
        enforceMaxChunkCount(qualitySegments, safeContext);
        embedAndPersistBatches(sourceDocument, qualitySegments, safeContext);
    }

    public void ingestParsedDocument(ParsedDocument document, SourceDocument sourceDocument,
                                     IngestionRunContext context) {
        long started = System.nanoTime();
        List<TextSegment> segments;
        try {
            context.reporter().assertOwned();
            context.reporter().report(DocumentIngestJobPhase.PREPROCESSING, 0, 0);
            segments = addMetadata(new StructuralDocumentChunker().split(document), sourceDocument, context);
            enforceMaxChunkCount(segments, context);
            context.getMetrics().setChunkCount(segments.size());
        } finally {
            context.getMetrics().recordPreprocessingDuration(System.nanoTime() - started);
        }
        context.reporter().assertOwned();
        embedAndPersistBatches(sourceDocument, segments, context);
    }

    private void embedAndPersistBatches(SourceDocument sourceDocument,
                                        List<TextSegment> qualitySegments,
                                        IngestionRunContext context) {
        if (!qualitySegments.isEmpty()) {
            int chunkCount = qualitySegments.size();
            int total = chunkCount * 3;
            int embeddingBatchSize = safeBatchSize(context.getEmbeddingBatchSize());
            int vectorBatchSize = safeBatchSize(context.getVectorWriteBatchSize());
            int maxInFlight = effectiveMaxInFlight(context);
            VectorBatchAccumulator accumulator = new VectorBatchAccumulator(
                    vectorBatchSize,
                    (embeddings, segments) -> writeVectorBatch(embeddings, segments, context)
            );

            runEmbeddingPipeline(
                    qualitySegments,
                    embeddingBatchSize,
                    maxInFlight,
                    total,
                    accumulator,
                    context
            );
            accumulator.flush();
            context.reporter().report(DocumentIngestJobPhase.VECTOR_INDEXING, chunkCount * 2, total);

            int elasticsearchBatchSize = safeBatchSize(context.getElasticsearchBulkBatchSize());
            long elasticsearchWriteStartedAt = System.nanoTime();
            try {
                elasticsearchChunkIndexService.indexSegments(
                        sourceDocument,
                        qualitySegments,
                        elasticsearchBatchSize
                );
            } finally {
                context.getMetrics().recordElasticsearchWrite(
                        System.nanoTime() - elasticsearchWriteStartedAt,
                        elasticsearchChunkIndexService.isEnabled()
                                ? batchCount(qualitySegments.size(), elasticsearchBatchSize)
                                : 0
                );
            }
            context.reporter().report(DocumentIngestJobPhase.BM25_INDEXING, total, total);
            log.info("成功写入知识库索引，共 {} 条记录", qualitySegments.size());
        } else {
            log.warn("没有有效的文本片段可以入库");
        }
    }

    private void runEmbeddingPipeline(List<TextSegment> segments,
                                      int embeddingBatchSize,
                                      int maxInFlight,
                                      int totalProgress,
                                      VectorBatchAccumulator accumulator,
                                      IngestionRunContext context) {
        ExecutorCompletionService<EmbeddingBatchResult> completionService =
                new ExecutorCompletionService<>(embeddingExecutor);
        Set<Future<EmbeddingBatchResult>> active = new HashSet<>();
        int nextStart = 0;
        int embeddedCount = 0;

        try {
            while (nextStart < segments.size() && active.size() < maxInFlight) {
                nextStart = submitEmbeddingBatch(
                        segments, nextStart, embeddingBatchSize, completionService, active, context);
            }

            while (!active.isEmpty()) {
                Future<EmbeddingBatchResult> completed = completionService.take();
                active.remove(completed);
                EmbeddingBatchResult result = completed.get();

                if (nextStart < segments.size()) {
                    nextStart = submitEmbeddingBatch(
                            segments, nextStart, embeddingBatchSize, completionService, active, context);
                }

                embeddedCount += result.segments().size();
                context.reporter().report(
                        DocumentIngestJobPhase.EMBEDDING,
                        embeddedCount,
                        totalProgress
                );
                accumulator.addAll(result.embeddings(), result.segments());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Embedding流水线被中断", e);
        } catch (ExecutionException e) {
            throw propagateEmbeddingFailure(e.getCause());
        } finally {
            active.forEach(future -> future.cancel(true));
        }
    }

    private int submitEmbeddingBatch(List<TextSegment> segments,
                                     int start,
                                     int embeddingBatchSize,
                                     ExecutorCompletionService<EmbeddingBatchResult> completionService,
                                     Set<Future<EmbeddingBatchResult>> active,
                                     IngestionRunContext context) {
        context.reporter().assertOwned();
        int end = Math.min(start + embeddingBatchSize, segments.size());
        List<TextSegment> batch = List.copyOf(segments.subList(start, end));
        Future<EmbeddingBatchResult> future = completionService.submit(() -> embedBatch(batch, context));
        active.add(future);
        return end;
    }

    private EmbeddingBatchResult embedBatch(List<TextSegment> segments, IngestionRunContext context) {
        long startedAt = System.nanoTime();
        try {
            List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
            if (embeddings.size() != segments.size()) {
                throw new IllegalStateException("Embedding结果数量与文本片段数量不一致: "
                        + embeddings.size() + " != " + segments.size());
            }
            return new EmbeddingBatchResult(segments, embeddings);
        } finally {
            context.getMetrics().recordEmbeddingBatch(System.nanoTime() - startedAt);
        }
    }

    private void writeVectorBatch(List<Embedding> embeddings,
                                  List<TextSegment> segments,
                                  IngestionRunContext context) {
        long startedAt = System.nanoTime();
        try {
            context.reporter().assertOwned();
            embeddingStore.addAll(embeddings, segments);
        } finally {
            context.getMetrics().recordPgVectorWrite(System.nanoTime() - startedAt);
        }
    }

    private int effectiveMaxInFlight(IngestionRunContext context) {
        int configured = safeBatchSize(context.getEmbeddingMaxInFlightPerDocument());
        int globalConcurrency = safeBatchSize(context.getEmbeddingConcurrency());
        return Math.min(configured, globalConcurrency);
    }

    private RuntimeException propagateEmbeddingFailure(Throwable cause) {
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Embedding批次执行失败", cause);
    }

    private record EmbeddingBatchResult(List<TextSegment> segments, List<Embedding> embeddings) {
    }

    /**
     * 生成规范化 chunk 列表，供向量索引和 BM25 索引复用。
     */
    public List<TextSegment> preprocess(Document document, SourceDocument sourceDocument) {
        return preprocess(document, sourceDocument, IngestionRunContext.legacy());
    }

    public List<TextSegment> preprocess(Document document,
                                        SourceDocument sourceDocument,
                                        IngestionRunContext context) {
        log.info("开始预处理文档: {}", sourceDocument.getTitle());
        context.reporter().report(DocumentIngestJobPhase.PREPROCESSING, 0, 0);

        // 1. 文本清洗
        String cleanedText = textCleaner.clean(document.text());
        Document cleanedDocument = Document.from(cleanedText, document.metadata());

        log.info("清洗完成，原始长度: {}, 清洗后长度: {}",
                document.text().length(), cleanedText.length());

        // 2. 选择切片策略
        ChunkingStrategy strategy = selectStrategy(sourceDocument.getTitle());
        log.info("选择切片策略: chunkSize={}, overlapSize={}",
                strategy.getChunkSize(), strategy.getOverlapSize());

        // 3. 文档切片
        DocumentSplitter splitter = new PrioritySeparatorDocumentSplitter(
                strategy.getChunkSize(),
                strategy.getOverlapSize(),
                strategy.getSeparators()
        );
        List<TextSegment> segments = splitter.split(cleanedDocument);

        log.info("切片完成，共 {} 个片段", segments.size());

        // 4. 添加元数据
        List<TextSegment> segmentsWithMetadata = addMetadata(segments, sourceDocument, context);

        // 5. Chunk级去重
        ChunkDeduplicator deduplicator = new ChunkDeduplicator(textCleaner);
        List<TextSegment> uniqueSegments = deduplicator.deduplicate(segmentsWithMetadata);

        ChunkDeduplicator.DeduplicationStats stats =
                deduplicator.getStats(segmentsWithMetadata.size(), uniqueSegments.size());
        log.info(stats.toString());

        // 6. 质量过滤
        List<TextSegment> qualitySegments = filterByQuality(uniqueSegments);
        log.info("质量过滤后保留 {} 个片段", qualitySegments.size());
        return qualitySegments;
    }

    /**
     * 根据文件扩展名选择切片策略
     */
    private ChunkingStrategy selectStrategy(String filename) {
        if (filename == null) {
            return ChunkingStrategy.defaultStrategy();
        }

        String lowerFilename = filename.toLowerCase();
        if (lowerFilename.endsWith(".pdf")) {
            return ChunkingStrategy.forPDF();
        } else if (lowerFilename.endsWith(".docx") || lowerFilename.endsWith(".doc")) {
            return ChunkingStrategy.forWord();
        } else if (lowerFilename.endsWith(".md") || lowerFilename.endsWith(".markdown")) {
            return ChunkingStrategy.forMarkdown();
        } else if (lowerFilename.endsWith(".txt") || lowerFilename.endsWith(".text")) {
            return ChunkingStrategy.forText();
        } else {
            return ChunkingStrategy.defaultStrategy();
        }
    }

    /**
     * 为每个片段添加元数据
     */
    private List<TextSegment> addMetadata(List<TextSegment> segments,
                                          SourceDocument sourceDocument,
                                          IngestionRunContext context) {
        List<TextSegment> result = new ArrayList<>();
        int totalChunks = segments.size();

        for (int i = 0; i < segments.size(); i++) {
            TextSegment segment = segments.get(i);
            Metadata metadata = DocumentMetadataBuilder.build(
                    sourceDocument,
                    i,
                    totalChunks,
                    context.getIngestVersion(),
                    context.getJobId()
            );

            // 合并原有元数据
            segment.metadata().toMap().forEach((key, value) -> putMetadataValue(metadata, key, value));

            TextSegment newSegment = TextSegment.from(segment.text(), metadata);
            result.add(newSegment);
        }

        return result;
    }

    /**
     * 质量过滤：去除过短或过长的片段
     */
    private List<TextSegment> filterByQuality(List<TextSegment> segments) {
        return segments.stream()
                .filter(segment -> textCleaner.isQualityText(
                        segment.text(),
                        50,    // 最小50字符
                        5000   // 最大5000字符
                ))
                .toList();
    }

    private void putMetadataValue(Metadata metadata, String key, Object value) {
        if (value == null) {
            metadata.put(key, "");
        } else if (value instanceof Integer integer) {
            metadata.put(key, integer);
        } else if (value instanceof Long longValue) {
            metadata.put(key, longValue);
        } else if (value instanceof Float floatValue) {
            metadata.put(key, floatValue);
        } else if (value instanceof Double doubleValue) {
            metadata.put(key, doubleValue);
        } else if (value instanceof java.util.UUID uuid) {
            metadata.put(key, uuid);
        } else {
            metadata.put(key, value.toString());
        }
    }

    private void enforceMaxChunkCount(List<TextSegment> segments, IngestionRunContext context) {
        Integer maxChunkCount = context.getMaxChunkCount();
        if (maxChunkCount != null && maxChunkCount > 0 && segments.size() > maxChunkCount) {
            throw new IllegalStateException("文档切片数量超过限制: " + segments.size() + " > " + maxChunkCount);
        }
    }

    private int safeBatchSize(Integer batchSize) {
        return batchSize == null || batchSize <= 0 ? 1 : batchSize;
    }

    private int batchCount(int itemCount, int batchSize) {
        return itemCount == 0 ? 0 : (itemCount + batchSize - 1) / batchSize;
    }
}
