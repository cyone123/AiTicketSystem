package com.smartticket.ai.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QueryRouter 与查询压缩器使用的同步 Mock 模型。
 */
public class MockChatModel implements ChatModel {

    private static final String ROUTE_PROMPT_MARKER = "ROUTER_SCHEMA_VERSION: multi-kb-v1";
    private static final Pattern CATALOG_ID = Pattern.compile("\\\"id\\\"\\s*:\\s*(\\d+)");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final BenchmarkMockProperties properties;

    public MockChatModel(BenchmarkMockProperties properties) {
        this.properties = properties;
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        String prompt = request.messages().toString();
        String answer = prompt.contains(ROUTE_PROMPT_MARKER)
                ? routeResponse(prompt)
                : properties.getTransformedQuery();
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(answer))
                .modelName("benchmark-mock")
                .build();
    }

    private String routeResponse(String prompt) {
        String route = properties.getRouteAnswer() == null
                ? RagEvaluationConstants.ROUTE_NO_ANSWER
                : properties.getRouteAnswer().trim().toUpperCase(Locale.ROOT);
        List<Long> selectedIds = RagEvaluationConstants.ROUTE_LOCAL_KB.equals(route)
                ? selectedKnowledgeBaseIds(prompt)
                : List.of();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("routeDecision", route);
        response.put("knowledgeBaseIds", selectedIds);
        response.put("reason", "benchmark-mock");
        try {
            return OBJECT_MAPPER.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法生成 benchmark 路由响应", e);
        }
    }

    private List<Long> selectedKnowledgeBaseIds(String prompt) {
        if (properties.getRouteKnowledgeBaseIds() != null
                && !properties.getRouteKnowledgeBaseIds().isEmpty()) {
            return List.copyOf(properties.getRouteKnowledgeBaseIds());
        }
        Matcher matcher = CATALOG_ID.matcher(prompt);
        return matcher.find() ? List.of(Long.valueOf(matcher.group(1))) : List.of();
    }
}
