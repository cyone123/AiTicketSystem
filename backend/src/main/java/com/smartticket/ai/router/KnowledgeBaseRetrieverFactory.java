package com.smartticket.ai.router;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.ai.retriever.ElasticsearchBm25ContentRetriever;
import com.smartticket.ai.retriever.LoggingContentRetriever;
import com.smartticket.ai.retriever.ReadyDocumentContentRetriever;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Component
public class KnowledgeBaseRetrieverFactory {

    private final PgVectorEmbeddingStore embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final ElasticsearchChunkIndexService chunkIndexService;
    private final HybridRetrievalProperties retrievalProperties;
    private final SourceDocumentMapper sourceDocumentMapper;

    public KnowledgeBaseRetrieverFactory(PgVectorEmbeddingStore embeddingStore,
                                         EmbeddingModel embeddingModel,
                                         ElasticsearchChunkIndexService chunkIndexService,
                                         HybridRetrievalProperties retrievalProperties,
                                         SourceDocumentMapper sourceDocumentMapper) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.chunkIndexService = chunkIndexService;
        this.retrievalProperties = retrievalProperties;
        this.sourceDocumentMapper = sourceDocumentMapper;
    }

    public List<ContentRetriever> create(Set<Long> knowledgeBaseIds, RagTraceCollector collector) {
        Set<Long> immutableIds = Set.copyOf(knowledgeBaseIds);
        List<String> metadataIds = immutableIds.stream().map(String::valueOf).toList();
        List<ContentRetriever> retrievers = new ArrayList<>(2);

        if (retrievalProperties.getStrategy().usesVector()) {
            ContentRetriever vector = EmbeddingStoreContentRetriever.builder()
                    .embeddingModel(embeddingModel)
                    .embeddingStore(embeddingStore)
                    .minScore(retrievalProperties.getVectorMinScore())
                    .maxResults(retrievalProperties.getVectorMaxResults())
                    .filter(MetadataFilterBuilder.metadataKey("knowledge_base_id").isIn(metadataIds))
                    .build();
            retrievers.add(new LoggingContentRetriever(
                    "Vector",
                    new ReadyDocumentContentRetriever(vector, sourceDocumentMapper, immutableIds),
                    collector
            ));
        }

        if (retrievalProperties.getStrategy().usesBm25()) {
            ContentRetriever bm25 = new ElasticsearchBm25ContentRetriever(
                    chunkIndexService,
                    retrievalProperties,
                    metadataIds
            );
            retrievers.add(new LoggingContentRetriever(
                    "BM25",
                    new ReadyDocumentContentRetriever(bm25, sourceDocumentMapper, immutableIds),
                    collector
            ));
        }
        return List.copyOf(retrievers);
    }
}
