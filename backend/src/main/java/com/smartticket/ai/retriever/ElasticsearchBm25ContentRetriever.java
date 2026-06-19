package com.smartticket.ai.retriever;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkDocument;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
public class ElasticsearchBm25ContentRetriever implements ContentRetriever {

    private final ElasticsearchChunkIndexService chunkIndexService;
    private final HybridRetrievalProperties properties;

    public ElasticsearchBm25ContentRetriever(ElasticsearchChunkIndexService chunkIndexService,
                                             HybridRetrievalProperties properties) {
        this.chunkIndexService = chunkIndexService;
        this.properties = properties;
    }

    @Override
    public List<Content> retrieve(Query query) {
        try {
            List<ElasticsearchChunkDocument> documents = chunkIndexService.search(
                    query.text(),
                    properties.getBm25MaxResults()
            );
            return documents.stream()
                    .map(this::toContent)
                    .toList();
        } catch (Exception e) {
            if (properties.getElasticsearchFailureMode() == HybridRetrievalProperties.FailureMode.DEGRADE) {
                log.warn("BM25 retriever failed, degrading to vector-only retrieval: {}", e.toString());
                return List.of();
            }
            throw e;
        }
    }

    private Content toContent(ElasticsearchChunkDocument document) {
        TextSegment segment = TextSegment.from(document.getText(), document.toMetadata());
        return Content.from(segment);
    }
}
