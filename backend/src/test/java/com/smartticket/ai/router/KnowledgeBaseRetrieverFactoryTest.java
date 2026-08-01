package com.smartticket.ai.router;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class KnowledgeBaseRetrieverFactoryTest {

    @Test
    void createsOnlyVectorRetrieverForVectorStrategy() {
        assertEquals(List.of("Vector"), create(HybridRetrievalProperties.Strategy.VECTOR_ONLY));
    }

    @Test
    void createsOnlyBm25RetrieverForBm25Strategy() {
        assertEquals(List.of("BM25"), create(HybridRetrievalProperties.Strategy.BM25_ONLY));
    }

    @Test
    void createsBothRetrieversForHybridRrfStrategy() {
        assertEquals(List.of("Vector", "BM25"), create(HybridRetrievalProperties.Strategy.HYBRID_RRF));
    }

    @Test
    void createsBothRetrieversForHybridRerankStrategy() {
        assertEquals(List.of("Vector", "BM25"), create(HybridRetrievalProperties.Strategy.HYBRID_RERANK));
    }

    private List<String> create(HybridRetrievalProperties.Strategy strategy) {
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setStrategy(strategy);
        KnowledgeBaseRetrieverFactory factory = new KnowledgeBaseRetrieverFactory(
                mock(PgVectorEmbeddingStore.class),
                mock(EmbeddingModel.class),
                mock(ElasticsearchChunkIndexService.class),
                properties,
                mock(SourceDocumentMapper.class)
        );
        return factory.create(Set.of(1L), null).stream()
                .map(this::retrieverName)
                .toList();
    }

    private String retrieverName(ContentRetriever retriever) {
        return (String) ReflectionTestUtils.getField(retriever, "name");
    }
}
