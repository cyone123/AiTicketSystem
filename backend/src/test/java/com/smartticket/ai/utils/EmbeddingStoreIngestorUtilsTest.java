package com.smartticket.ai.utils;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import dev.langchain4j.store.embedding.filter.Filter;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EmbeddingStoreIngestorUtilsTest {

    @Test
    void deleteEmbeddingsDeletesPgVectorAndElasticsearchChunks() {
        EmbeddingStoreIngestorUtils utils = new EmbeddingStoreIngestorUtils();
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);

        ReflectionTestUtils.setField(utils, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(utils, "elasticsearchChunkIndexService", chunkIndexService);

        utils.deleteEmbeddings(7L);

        verify(embeddingStore).removeAll(any(Filter.class));
        verify(chunkIndexService).deleteBySourceDocumentId(7L);
    }

    @Test
    void deleteEmbeddingsByVersionDeletesPgVectorAndElasticsearchChunks() {
        EmbeddingStoreIngestorUtils utils = new EmbeddingStoreIngestorUtils();
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);

        ReflectionTestUtils.setField(utils, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(utils, "elasticsearchChunkIndexService", chunkIndexService);

        utils.deleteEmbeddingsByVersion("version-1");

        verify(embeddingStore).removeAll(any(Filter.class));
        verify(chunkIndexService).deleteByIngestVersion("version-1");
    }
}
