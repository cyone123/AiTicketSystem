package com.smartticket.ai.router;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.service.KnowledgeBaseService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MultiKnowledgeBaseQueryRouterTest {

    private final KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
    private final KnowledgeBaseRetrieverFactory retrieverFactory = mock(KnowledgeBaseRetrieverFactory.class);
    private final ChatModel chatModel = mock(ChatModel.class);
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
                "{\"routeDecision\":\"LOCAL_KB\",\"knowledgeBaseIds\":[2,1,2],\"reason\":\"cross-domain\"}"
        ));
        ContentRetriever vector = query -> List.of();
        ContentRetriever bm25 = query -> List.of();
        RagTraceCollector trace = RagTraceContext.start();
        when(retrieverFactory.create(Set.of(1L, 2L), trace)).thenReturn(List.of(vector, bm25));

        Collection<ContentRetriever> routed = router.route(Query.from("question"));

        assertEquals(2, routed.size());
        assertEquals(RagEvaluationConstants.ROUTE_LOCAL_KB, trace.getRouteDecision());
        assertEquals(Set.of(1L, 2L), Set.copyOf(trace.getSelectedKnowledgeBaseIds()));
        verify(retrieverFactory).create(Set.of(1L, 2L), trace);
    }

    @Test
    void failsClosedForUnknownKnowledgeBase() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response(
                "{\"routeDecision\":\"LOCAL_KB\",\"knowledgeBaseIds\":[1,99],\"reason\":\"invalid\"}"
        ));
        RagTraceCollector trace = RagTraceContext.start();

        assertEquals(List.of(), router.route(Query.from("question")));
        assertEquals(RagEvaluationConstants.ROUTE_ROUTER_ERROR, trace.getRouteDecision());
        assertNotNull(trace.getErrorMessage());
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
    void evaluationPropagatesMalformedRouterOutputAsError() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response("not-json"));
        RagTraceCollector trace = RagTraceContext.start();
        trace.setTraceType(RagEvaluationConstants.TRACE_EVALUATION);

        assertThrows(RuntimeException.class, () -> router.route(Query.from("question")));
        assertEquals(RagEvaluationConstants.ROUTE_ROUTER_ERROR, trace.getRouteDecision());
        assertNotNull(trace.getErrorMessage());
    }

    @Test
    void supportsTicketEscalationWithoutRetrieval() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response(
                "{\"routeDecision\":\"TICKET_ESCALATION\",\"knowledgeBaseIds\":[],\"reason\":\"manual action\"}"
        ));
        RagTraceCollector trace = RagTraceContext.start();

        assertEquals(List.of(), router.route(Query.from("question")));
        assertEquals(RagEvaluationConstants.ROUTE_TICKET_ESCALATION, trace.getRouteDecision());
        assertEquals(List.of(), trace.getSelectedKnowledgeBaseIds());
        assertNull(trace.getErrorMessage());
        verifyNoInteractions(retrieverFactory);
    }

    @Test
    void supportsSemanticNoAnswerWithoutTreatingItAsFailure() {
        when(knowledgeBaseService.listEnabled()).thenReturn(List.of(kb(1L)));
        when(chatModel.chat(any(UserMessage.class))).thenReturn(response(
                "{\"routeDecision\":\"NO_ANSWER\",\"knowledgeBaseIds\":[],\"reason\":\"unrelated\"}"
        ));
        RagTraceCollector trace = RagTraceContext.start();

        assertEquals(List.of(), router.route(Query.from("question")));
        assertEquals(RagEvaluationConstants.ROUTE_NO_ANSWER, trace.getRouteDecision());
        assertNull(trace.getErrorMessage());
        verifyNoInteractions(retrieverFactory);
    }

    @Test
    void normalizesOnlySupportedEvaluationRoutes() {
        assertEquals(RagEvaluationConstants.ROUTE_LOCAL_KB,
                MultiKnowledgeBaseQueryRouter.normalizeRouteDecision(" local_kb "));
        assertEquals(RagEvaluationConstants.ROUTE_TICKET_ESCALATION,
                MultiKnowledgeBaseQueryRouter.normalizeRouteDecision("TICKET_ESCALATION"));
        assertEquals(RagEvaluationConstants.ROUTE_NO_ANSWER,
                MultiKnowledgeBaseQueryRouter.normalizeRouteDecision("NO_ANSWER"));
        assertNull(MultiKnowledgeBaseQueryRouter.normalizeRouteDecision("unexpected"));
        assertNull(MultiKnowledgeBaseQueryRouter.normalizeRouteDecision("不是"));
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
