package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 不访问网络、延迟和失败模式均可配置的流式模型。
 */
public class MockStreamingChatModel implements StreamingChatModel {

    private static final int FAILURE_BUCKETS = 10_000;

    private final BenchmarkMockProperties properties;
    private final AtomicLong requestSequence = new AtomicLong();

    public MockStreamingChatModel(BenchmarkMockProperties properties) {
        this.properties = properties;
    }

    @Override
    public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
        long requestNumber = requestSequence.incrementAndGet();
        Thread.ofVirtual()
                .name("mock-streaming-chat-" + requestNumber)
                .start(() -> streamResponse(request, handler, requestNumber));
    }

    private void streamResponse(ChatRequest request,
                                StreamingChatResponseHandler handler,
                                long requestNumber) {
        StringBuilder answer = new StringBuilder();
        try {
            sleep(properties.getFirstTokenDelayMs());
            boolean shouldFail = shouldFail(requestNumber);
            int tokenCount = Math.max(0, properties.getTokenCount());
            int failAfter = Math.max(0, properties.getFailAfterTokens());
            if (shouldFail && (failAfter == 0 || tokenCount == 0)) {
                throw new IllegalStateException("benchmark mock failure before first token");
            }
            int effectiveFailAfter = Math.min(failAfter, tokenCount);

            for (int i = 0; i < tokenCount; i++) {
                String token = properties.getResponseTokenPrefix() + (i + 1) + " ";
                answer.append(token);
                handler.onPartialResponse(token);
                if (shouldFail && i + 1 >= effectiveFailAfter) {
                    throw new IllegalStateException("benchmark mock failure after " + (i + 1) + " tokens");
                }
                if (i + 1 < tokenCount) {
                    sleep(properties.getTokenIntervalMs());
                }
            }

            int inputTokens = Math.max(1, request.messages().toString().length() / 4);
            TokenUsage usage = new TokenUsage(inputTokens, tokenCount, inputTokens + tokenCount);
            handler.onCompleteResponse(ChatResponse.builder()
                    .aiMessage(AiMessage.from(answer.toString()))
                    .modelName("benchmark-mock")
                    .tokenUsage(usage)
                    .build());
        } catch (Throwable error) {
            handler.onError(error);
        }
    }

    private boolean shouldFail(long requestNumber) {
        double failureRate = Math.max(0.0, Math.min(1.0, properties.getFailureRate()));
        if (failureRate <= 0.0) {
            return false;
        }
        long mixed = mix64(requestNumber ^ properties.getSeed());
        int bucket = (int) Math.floorMod(mixed, FAILURE_BUCKETS);
        return bucket < Math.round(failureRate * FAILURE_BUCKETS);
    }

    private long mix64(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    private void sleep(long millis) throws InterruptedException {
        if (millis > 0) {
            TimeUnit.MILLISECONDS.sleep(millis);
        }
    }
}
