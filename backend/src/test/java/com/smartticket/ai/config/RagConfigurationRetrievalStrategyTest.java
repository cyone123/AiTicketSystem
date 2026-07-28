package com.smartticket.ai.config;

import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.rag.query.router.QueryRouter;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

class RagConfigurationRetrievalStrategyTest {

    @Test
    void selectsOnlyVectorRetrieverForVectorStrategy() {
        ContentRetriever vector = mock(ContentRetriever.class);
        ContentRetriever bm25 = mock(ContentRetriever.class);

        Collection<ContentRetriever> selected = route(
                HybridRetrievalProperties.Strategy.VECTOR_ONLY, vector, bm25);

        assertEquals(1, selected.size());
        assertSame(vector, selected.iterator().next());
    }

    @Test
    void selectsBothRetrieversForHybridStrategy() {
        ContentRetriever vector = mock(ContentRetriever.class);
        ContentRetriever bm25 = mock(ContentRetriever.class);

        Collection<ContentRetriever> selected = route(
                HybridRetrievalProperties.Strategy.HYBRID_RRF, vector, bm25);

        assertEquals(2, selected.size());
        assertTrueContainsSame(selected, vector);
        assertTrueContainsSame(selected, bm25);
    }

    @Test
    void normalizesSupportedEvaluationRoutes() {
        assertEquals("LOCAL_KB", RagConfiguration.normalizeRouteDecision("LOCAL_KB"));
        assertEquals("TICKET_ESCALATION",
                RagConfiguration.normalizeRouteDecision("TICKET_ESCALATION"));
        assertEquals("NO_ANSWER", RagConfiguration.normalizeRouteDecision("NO_ANSWER"));
        assertEquals("NO_ANSWER", RagConfiguration.normalizeRouteDecision("unexpected"));
        assertEquals("NO_ANSWER", RagConfiguration.normalizeRouteDecision("不是"));
    }

    private Collection<ContentRetriever> route(HybridRetrievalProperties.Strategy strategy,
                                                ContentRetriever vector,
                                                ContentRetriever bm25) {
        RagConfiguration configuration = new RagConfiguration();
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setStrategy(strategy);
        ReflectionTestUtils.setField(configuration, "hybridRetrievalProperties", properties);
        ReflectionTestUtils.setField(configuration, "chatModel", new AlwaysLocalKnowledgeChatModel());
        QueryRouter router = configuration.queryRouter(vector, bm25);
        return router.route(Query.from("学生手册问题"));
    }

    private void assertTrueContainsSame(Collection<ContentRetriever> values,
                                        ContentRetriever expected) {
        org.junit.jupiter.api.Assertions.assertTrue(
                values.stream().anyMatch(value -> value == expected));
    }

    private static class AlwaysLocalKnowledgeChatModel implements ChatModel {
        @Override
        public ChatResponse chat(ChatMessage... messages) {
            return ChatResponse.builder().aiMessage(AiMessage.from("是")).build();
        }
    }
}
