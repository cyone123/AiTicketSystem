package com.smartticket.ai.utils;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.ai.parsing.DocumentParsingService;
import com.smartticket.ai.parsing.ParsedDocument;
import com.smartticket.ai.parsing.ParsingArtifactStore;
import com.smartticket.ai.preprocessor.DocumentPreprocessingService;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.ai.preprocessor.IngestionRunContext;
import com.smartticket.constant.DocumentIngestJobPhase;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import com.smartticket.properties.FileProperties;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.document.parser.apache.poi.ApachePoiDocumentParser;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Optional;

@Slf4j
@Component
public class EmbeddingStoreIngestorUtils {

    @Resource
    private PgVectorEmbeddingStore embeddingStore;

    @Resource
    private FileProperties fileProperties;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;

    @Resource
    private DocumentPreprocessingService preprocessingService;

    @Resource
    private ElasticsearchChunkIndexService elasticsearchChunkIndexService;

    @Resource
    private DocumentIngestionProperties ingestionProperties;

    @Resource
    private DocumentParsingService mineruParser;

    @Resource
    private ParsingArtifactStore parsingArtifactStore;

    /**
     * 文档入库主方法（使用增强预处理）
     * @param sourceDocument 源文档实体
     */
    public void ingest(SourceDocument sourceDocument){
        ingest(sourceDocument, null, IngestionProgressReporter.noop());
    }

    public void ingest(SourceDocument sourceDocument,
                       DocumentIngestJob job,
                       IngestionProgressReporter progressReporter) {
        long ingestionStartedAt = System.nanoTime();
        IngestionRunContext context = IngestionRunContext.from(
                job == null ? null : job.getId(),
                job == null ? null : job.getIngestVersion(),
                ingestionProperties,
                progressReporter
        );
        boolean success = false;
        try {
            log.info("开始处理文档: {}", sourceDocument.getTitle());

            String filename = sourceDocument.getTitle();
            String extension = Optional.ofNullable(filename)
                    .filter(f -> f.contains("."))
                    .map(f -> f.substring(filename.lastIndexOf(".")))
                    .orElse("");

            context.reporter().report(DocumentIngestJobPhase.PARSING, 0, 0);
            long parsingStartedAt = System.nanoTime();
            Document document = null;
            ParsedDocument parsed = null;
            try {
                Path file = Path.of(fileProperties.getLocation(), sourceDocument.getStorageName());
                if (mineruParser.supports(extension)) {
                    parsed = mineruParser.parse(file, sourceDocument, job, context.reporter());
                } else {
                    document = FileSystemDocumentLoader.loadDocument(file, selectParser(extension));
                }
            } finally {
                context.getMetrics().recordParsingDuration(System.nanoTime() - parsingStartedAt);
            }
            context.reporter().assertOwned();
            context.reporter().report(DocumentIngestJobPhase.PARSING, 1, 1);
            if (parsed != null) {
                preprocessingService.ingestParsedDocument(parsed, sourceDocument, context);
            } else {
                preprocessingService.ingestWithPreprocessing(document, sourceDocument, context);
            }

            // 更新状态为已处理
            if (job == null) {
                sourceDocumentMapper.update(
                        new UpdateWrapper<SourceDocument>()
                                .eq("id", sourceDocument.getId())
                                .set("status", SourceDocumentStatus.READY)
                );
            }

            log.info("文档处理完成: {}", sourceDocument.getTitle());
            success = true;

        } catch (Exception e) {
            log.error("文档处理失败: {}, 错误: {}", sourceDocument.getTitle(), e.getMessage(), e);
            throw new RuntimeException("文档处理失败: " + e.getMessage(), e);
        } finally {
            context.getMetrics().recordIngestionDuration(System.nanoTime() - ingestionStartedAt);
            log.info("文档入库指标: jobId={}, documentId={}, title={}, ingestVersion={}, success={}, "
                            + "ingestionDurationMs={}, parsingDurationMs={}, preprocessingDurationMs={}, "
                            + "embeddingDurationMs={}, embeddingBatchCount={}, pgVectorWriteDurationMs={}, "
                            + "pgVectorWriteBatchCount={}, elasticsearchWriteDurationMs={}, "
                            + "elasticsearchWriteBatchCount={}, chunkCount={}",
                    job == null ? null : job.getId(),
                    sourceDocument.getId(),
                    sourceDocument.getTitle(),
                    job == null ? null : job.getIngestVersion(),
                    success,
                    context.getMetrics().getIngestionDurationMs(),
                    context.getMetrics().getParsingDurationMs(),
                    context.getMetrics().getPreprocessingDurationMs(),
                    context.getMetrics().getEmbeddingDurationMs(),
                    context.getMetrics().getEmbeddingBatchCount(),
                    context.getMetrics().getPgVectorWriteDurationMs(),
                    context.getMetrics().getPgVectorWriteBatchCount(),
                    context.getMetrics().getElasticsearchWriteDurationMs(),
                    context.getMetrics().getElasticsearchWriteBatchCount(),
                    context.getMetrics().getChunkCount());
        }
    }

    /**
     * 根据扩展名选择合适的解析器
     */
    private DocumentParser selectParser(String extension) {
        return switch (extension.toLowerCase()) {
            case ".pdf" -> new ApachePdfBoxDocumentParser();
            case ".txt", ".text" -> new TextDocumentParser();
            case ".docx", ".doc" -> new ApachePoiDocumentParser();
            default -> new ApacheTikaDocumentParser();
        };
    }

    public void deleteParsingArtifacts(Long documentId) {
        parsingArtifactStore.deleteDocument(documentId);
    }

    public void deleteEmbeddings(Long documentId) {
        if (documentId == null) {
            return;
        }
        embeddingStore.removeAll(MetadataFilterBuilder.metadataKey("source_doc_id").isEqualTo(documentId.toString()));
        elasticsearchChunkIndexService.deleteBySourceDocumentId(documentId);
    }

    public void deleteEmbeddingsByVersion(String ingestVersion) {
        if (ingestVersion == null || ingestVersion.isBlank()) {
            return;
        }
        embeddingStore.removeAll(MetadataFilterBuilder.metadataKey("ingest_version").isEqualTo(ingestVersion));
        elasticsearchChunkIndexService.deleteByIngestVersion(ingestVersion);
    }

}
