package com.smartticket.ai.retriever;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

import java.util.List;

public class ElasticsearchVectorContentRetriever implements ContentRetriever {

    private final ElasticsearchChunkIndexService chunkIndexService;
    private final EmbeddingModel embeddingModel;
    private final HybridRetrievalProperties properties;
    private final List<String> knowledgeBaseIds;

    public ElasticsearchVectorContentRetriever(ElasticsearchChunkIndexService chunkIndexService,
                                               EmbeddingModel embeddingModel,
                                               HybridRetrievalProperties properties,
                                               List<String> knowledgeBaseIds) {
        this.chunkIndexService = chunkIndexService;
        this.embeddingModel = embeddingModel;
        this.properties = properties;
        this.knowledgeBaseIds = List.copyOf(knowledgeBaseIds);
    }

    @Override
    public List<Content> retrieve(Query query) {
        float[] vector = embeddingModel.embed(query.text()).content().vector();
        return chunkIndexService.searchVector(vector, properties.getVectorMaxResults(),
                        properties.getVectorMinScore(), knowledgeBaseIds).stream()
                .map(document -> Content.from(TextSegment.from(document.getText(), document.toMetadata())))
                .toList();
    }
}
