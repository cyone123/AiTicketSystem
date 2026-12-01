package com.smartticket.ai.utils;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EmbeddingStoreIngestorUtilsTest {

    @Test
    void deleteEmbeddingsDeletesElasticsearchChunks() {
        EmbeddingStoreIngestorUtils utils = new EmbeddingStoreIngestorUtils();
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);

        ReflectionTestUtils.setField(utils, "elasticsearchChunkIndexService", chunkIndexService);

        utils.deleteEmbeddings(7L);

        verify(chunkIndexService).deleteBySourceDocumentId(7L);
    }

    @Test
    void deleteEmbeddingsByVersionDeletesElasticsearchChunks() {
        EmbeddingStoreIngestorUtils utils = new EmbeddingStoreIngestorUtils();
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);

        ReflectionTestUtils.setField(utils, "elasticsearchChunkIndexService", chunkIndexService);

        utils.deleteEmbeddingsByVersion("version-1");

        verify(chunkIndexService).deleteByIngestVersion("version-1");
    }
}
