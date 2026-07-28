package com.smartticket.ai.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetrievalConfigSnapshotProviderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void recordsEffectiveStateAndWarningsWithoutSecrets() throws Exception {
        HybridRetrievalProperties hybrid = new HybridRetrievalProperties();
        hybrid.setStrategy(HybridRetrievalProperties.Strategy.HYBRID_RERANK);
        ElasticsearchProperties elasticsearch = new ElasticsearchProperties();
        elasticsearch.setEnabled(false);
        RerankerProperties reranker = new RerankerProperties();
        reranker.setEnabled(true);
        reranker.setApiKey("");
        RetrievalConfigSnapshotProvider provider =
                new RetrievalConfigSnapshotProvider(hybrid, elasticsearch, reranker, objectMapper);

        String snapshot = provider.currentSnapshot();
        JsonNode json = objectMapper.readTree(snapshot);

        assertEquals("HYBRID_RERANK", json.get("strategy").asText());
        assertFalse(json.get("bm25Active").asBoolean());
        assertFalse(json.get("rerankerActive").asBoolean());
        assertEquals(2, json.get("warnings").size());
        assertTrue(snapshot.contains("BM25_REQUESTED_BUT_ELASTICSEARCH_DISABLED"));
        assertFalse(snapshot.contains("apiKey"));
    }
}
