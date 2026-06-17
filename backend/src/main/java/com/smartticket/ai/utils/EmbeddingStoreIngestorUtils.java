package com.smartticket.ai.utils;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.ai.preprocessor.DocumentPreprocessingService;
import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.FileProperties;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.document.parser.apache.poi.ApachePoiDocumentParser;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Slf4j
@Component
public class EmbeddingStoreIngestorUtils {

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private PgVectorEmbeddingStore embeddingStore;

    @Resource
    private FileProperties fileProperties;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;

    @Resource
    private DocumentPreprocessingService preprocessingService;

    /**
     * 文档入库主方法（使用增强预处理）
     * @param sourceDocument 源文档实体
     */
    public void ingest(SourceDocument sourceDocument){
        try {
            log.info("开始处理文档: {}", sourceDocument.getTitle());

            String filename = sourceDocument.getTitle();
            String extension = Optional.ofNullable(filename)
                    .filter(f -> f.contains("."))
                    .map(f -> f.substring(filename.lastIndexOf(".")))
                    .orElse("");

            // 选择解析器
            DocumentParser documentParser = selectParser(extension);

            // 加载文档
            Document document = FileSystemDocumentLoader.loadDocument(
                    fileProperties.getLocation() + sourceDocument.getStorageName(),
                    documentParser
            );

            // 使用增强预处理服务（P0+P1功能）
            preprocessingService.ingestWithPreprocessing(document, sourceDocument);

            // 更新状态为已处理
            sourceDocumentMapper.update(
                    new UpdateWrapper<SourceDocument>()
                            .eq("id", sourceDocument.getId())
                            .setSql("status = 2")
            );

            log.info("文档处理完成: {}", sourceDocument.getTitle());

        } catch (Exception e) {
            log.error("文档处理失败: {}, 错误: {}", sourceDocument.getTitle(), e.getMessage(), e);
            throw new RuntimeException("文档处理失败: " + e.getMessage(), e);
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

    // ============= 以下为向后兼容的遗留方法 =============

    /**
     * @deprecated 使用 preprocessingService.ingestWithPreprocessing() 代替
     */
    @Deprecated
    public void defaultIngest(Document document){
        EmbeddingStoreIngestor defaultEmbeddingStoreIngestor = EmbeddingStoreIngestor.builder()
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build();
        defaultEmbeddingStoreIngestor.ingest(document);
    }

    /**
     * @deprecated 使用 preprocessingService.ingestWithPreprocessing() 代替
     */
    @Deprecated
    public void customIngest(Document document, int segmentCharSize, int overlapCharSize){
        DocumentSplitter documentSplitter = DocumentSplitters.recursive(segmentCharSize, overlapCharSize);
        List<TextSegment> textSegments = documentSplitter.split(document);
        List<Embedding> embeddings = embeddingModel.embedAll(textSegments).content();
        embeddingStore.addAll(embeddings, textSegments);
    }
}
