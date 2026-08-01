package com.smartticket.ai.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
import com.smartticket.service.KnowledgeBaseService;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setId(7L);
        knowledgeBase.setName("学生手册");
        knowledgeBase.setDescription("学生管理规定");
        knowledgeBase.setStatus(1);
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(knowledgeBase));
        RetrievalConfigSnapshotProvider provider =
                new RetrievalConfigSnapshotProvider(
                        hybrid,
                        elasticsearch,
                        reranker,
                        objectMapper,
                        knowledgeBaseService,
                        mock(ChatModel.class),
                        "router-model"
                );

        String snapshot = provider.currentSnapshot();
        JsonNode json = objectMapper.readTree(snapshot);

        assertEquals("HYBRID_RERANK", json.get("strategy").asText());
        assertEquals(12, json.get("fusionCandidateMaxResults").asInt());
        assertFalse(json.get("bm25Active").asBoolean());
        assertFalse(json.get("rerankerActive").asBoolean());
        assertEquals(2, json.get("warnings").size());
        assertTrue(snapshot.contains("BM25_REQUESTED_BUT_ELASTICSEARCH_DISABLED"));
        assertEquals("multi-kb-v1", json.get("routerSchemaVersion").asText());
        assertEquals("router-model", json.get("routerModelName").asText());
        assertEquals(7L, json.get("knowledgeBaseCatalog").get(0).get("id").asLong());
        assertEquals(64, json.get("routerPromptSha256").asText().length());
        assertEquals(64, json.get("knowledgeBaseCatalogSha256").asText().length());
        assertFalse(snapshot.contains("apiKey"));
    }
}
