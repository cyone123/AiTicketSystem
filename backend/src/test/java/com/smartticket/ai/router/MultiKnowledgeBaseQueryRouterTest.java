package com.smartticket.ai.router;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.service.KnowledgeBaseService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MultiKnowledgeBaseQueryRouterTest {

    private final KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
    private final KnowledgeBaseRetrieverFactory retrieverFactory = mock(KnowledgeBaseRetrieverFactory.class);
    private final OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
    private final MultiKnowledgeBaseQueryRouter router = new MultiKnowledgeBaseQueryRouter(
            knowledgeBaseService,
            retrieverFactory,
            chatModel,
            new ObjectMapper()
    );

    @AfterEach
    void clearTrace() {
        RagTraceContext.clear();
    }

    @Test
    void routesToDeduplicatedValidKnowledgeBases() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L), kb(2L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response(
                "{\"knowledgeBaseIds\":[2,1,2],\"reason\":\"cross-domain\"}"
        ));
        ContentRetriever vector = query -> List.of();
        ContentRetriever bm25 = query -> List.of();
        when(retrieverFactory.create(Set.of(1L, 2L))).thenReturn(List.of(vector, bm25));
        RagTraceCollector trace = RagTraceContext.start();

        Collection<ContentRetriever> routed = router.route(Query.from("question"));

        assertEquals(2, routed.size());
        assertEquals(RagEvaluationConstants.ROUTE_LOCAL_KB, trace.getRouteDecision());
        assertEquals(Set.of(1L, 2L), Set.copyOf(trace.getSelectedKnowledgeBaseIds()));
        verify(retrieverFactory).create(Set.of(1L, 2L));
    }

    @Test
    void failsClosedForUnknownKnowledgeBase() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response(
                "{\"knowledgeBaseIds\":[1,99],\"reason\":\"invalid\"}"
        ));
        RagTraceCollector trace = RagTraceContext.start();

        assertEquals(List.of(), router.route(Query.from("question")));
        assertEquals(RagEvaluationConstants.ROUTE_NO_ANSWER, trace.getRouteDecision());
        verifyNoInteractions(retrieverFactory);
    }

    @Test
    void failsClosedForMalformedJson() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response("not-json"));

        assertEquals(List.of(), router.route(Query.from("question")));
        verifyNoInteractions(retrieverFactory);
    }

    @Test
    void emptyCatalogSkipsModelCall() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of());

        assertEquals(List.of(), router.route(Query.from("question")));
        verifyNoInteractions(chatModel, retrieverFactory);
    }

    private KnowledgeBase kb(Long id) {
        KnowledgeBase value = new KnowledgeBase();
        value.setId(id);
        value.setName("KB-" + id);
        value.setDescription("Description-" + id);
        value.setStatus(1);
        return value;
    }

    private ChatResponse response(String text) {
        return ChatResponse.builder().aiMessage(AiMessage.from(text)).build();
    }
}
