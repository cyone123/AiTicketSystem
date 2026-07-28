package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

/**
 * QueryRouter 与查询压缩器使用的同步 Mock 模型。
 */
public class MockChatModel implements ChatModel {

    private static final String ROUTE_PROMPT_MARKER = "只回答类别英文名";

    private final BenchmarkMockProperties properties;

    public MockChatModel(BenchmarkMockProperties properties) {
        this.properties = properties;
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        String prompt = request.messages().toString();
        String answer = prompt.contains(ROUTE_PROMPT_MARKER)
                ? properties.getRouteAnswer()
                : properties.getTransformedQuery();
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(answer))
                .modelName("benchmark-mock")
                .build();
    }
}
