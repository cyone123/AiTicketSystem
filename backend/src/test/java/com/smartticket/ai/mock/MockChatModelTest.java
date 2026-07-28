package com.smartticket.ai.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MockChatModelTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void returnsMultiKnowledgeBaseRouterSchemaAndUsesConfiguredIds() throws Exception {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        properties.setRouteAnswer(RagEvaluationConstants.ROUTE_LOCAL_KB);
        properties.setRouteKnowledgeBaseIds(List.of(2L, 3L));
        MockChatModel model = new MockChatModel(properties);

        String answer = model.chat(UserMessage.from(
                "ROUTER_SCHEMA_VERSION: multi-kb-v1 目录：[{\"id\":1}]"
        )).aiMessage().text();
        JsonNode json = OBJECT_MAPPER.readTree(answer);

        assertEquals(RagEvaluationConstants.ROUTE_LOCAL_KB, json.get("routeDecision").asText());
        assertEquals(List.of(2L, 3L), OBJECT_MAPPER.convertValue(
                json.get("knowledgeBaseIds"),
                OBJECT_MAPPER.getTypeFactory().constructCollectionType(List.class, Long.class)
        ));
    }

    @Test
    void selectsFirstCatalogIdWhenNoIdsAreConfigured() throws Exception {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        MockChatModel model = new MockChatModel(properties);

        String answer = model.chat(UserMessage.from(
                "ROUTER_SCHEMA_VERSION: multi-kb-v1 目录：[{\"id\":7},{\"id\":8}]"
        )).aiMessage().text();

        assertEquals(7L, OBJECT_MAPPER.readTree(answer)
                .get("knowledgeBaseIds").get(0).asLong());
    }

    @Test
    void keepsQueryCompressionResponseDeterministic() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        properties.setTransformedQuery("fixed-query");
        MockChatModel model = new MockChatModel(properties);

        assertEquals("fixed-query",
                model.chat(UserMessage.from("compress this")).aiMessage().text());
    }
}
