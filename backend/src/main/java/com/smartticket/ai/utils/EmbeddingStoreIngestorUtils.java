package com.smartticket.ai.utils;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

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

    public void ingest(SourceDocument sourceDocument){
        try {
            String filename = sourceDocument.getTitle();
            String extension = Optional.ofNullable(filename)
                    .filter(f -> f.contains("."))
                    .map(f -> f.substring(filename.lastIndexOf("."))
                    ).orElse("");
            Document document = null;
            DocumentParser documentParser = switch (extension) {
                case ".pdf" -> new ApachePdfBoxDocumentParser();
                case ".text" -> new TextDocumentParser();
                case ".docx" -> new ApachePoiDocumentParser();
                default -> new ApacheTikaDocumentParser();
            };

            document = FileSystemDocumentLoader.loadDocument(fileProperties.getLocation() + sourceDocument.getStorageName(), documentParser);

            //选择ingest方案
            defaultIngest(document);

            sourceDocumentMapper.update(new UpdateWrapper<SourceDocument>().eq("id", sourceDocument.getId()).setSql("status = 2"));

        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }
    }

    public void defaultIngest(Document document){
        EmbeddingStoreIngestor defaultEmbeddingStoreIngestor = EmbeddingStoreIngestor.builder()
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build();
        defaultEmbeddingStoreIngestor.ingest(document);
    }
    //TODO: 自定义文档分片嵌入
    public void customIngest(Document document, int segmentCharSize, int overlapCharSize){
        DocumentSplitter documentSplitter = DocumentSplitters.recursive(segmentCharSize, overlapCharSize);
        List<TextSegment> textSegments = documentSplitter.split(document);
        List<Embedding> embeddings = embeddingModel.embedAll(textSegments).content();
        embeddingStore.addAll(embeddings, textSegments);
    }
}
