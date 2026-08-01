package com.smartticket.ai.mock;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;

import java.util.concurrent.TimeUnit;

/**
 * 不访问网络、延迟和失败模式均可配置的流式模型。
 */
public class MockStreamingChatModel implements StreamingChatModel {

    private static final int FAILURE_BUCKETS = 10_000;

    private final String modelId;
    private final MockModelFaultRegistry faultRegistry;

    public MockStreamingChatModel(String modelId, MockModelFaultRegistry faultRegistry) {
        this.modelId = modelId;
        this.faultRegistry = faultRegistry;
    }

    @Override
    public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
        MockModelFaultRegistry.Invocation invocation = faultRegistry.nextInvocation(modelId);
        long requestNumber = invocation.requestNumber();
        Thread.ofVirtual()
                .name("mock-streaming-chat-" + safeThreadName(modelId) + "-" + requestNumber)
                .start(() -> streamResponse(request, handler, invocation));
    }

    private void streamResponse(ChatRequest request,
                                StreamingChatResponseHandler handler,
                                MockModelFaultRegistry.Invocation invocation) {
        MockModelFaultRegistry.Policy policy = invocation.policy();
        StringBuilder answer = new StringBuilder();
        try {
            sleep(policy.firstTokenDelayMs() + policy.additionalDelayMs());
            if (policy.hang()) {
                // 故意不调用完成或失败回调，由被测链路的 timeout 终止本次调用。
                return;
            }
            boolean shouldFail = shouldFail(invocation.requestNumber(), policy);
            int tokenCount = policy.tokenCount();
            int failAfter = policy.failAfterTokens();
            if (shouldFail && (failAfter == 0 || tokenCount == 0)) {
                throw new IllegalStateException("benchmark mock failure before first token: modelId=" + modelId);
            }

            for (int i = 0; i < tokenCount; i++) {
                String token = policy.responseTokenPrefix() + (i + 1) + " ";
                answer.append(token);
                handler.onPartialResponse(token);
                if (shouldFail && i + 1 == failAfter) {
                    throw new IllegalStateException("benchmark mock failure after " + (i + 1)
                            + " tokens: modelId=" + modelId);
                }
                if (i + 1 < tokenCount) {
                    sleep(policy.tokenIntervalMs());
                }
            }

            int inputTokens = Math.max(1, request.messages().toString().length() / 4);
            TokenUsage usage = new TokenUsage(inputTokens, tokenCount, inputTokens + tokenCount);
            handler.onCompleteResponse(ChatResponse.builder()
                    .aiMessage(AiMessage.from(answer.toString()))
                    .modelName("benchmark-mock:" + modelId)
                    .tokenUsage(usage)
                    .build());
        } catch (Throwable error) {
            handler.onError(error);
        }
    }

    private boolean shouldFail(long requestNumber, MockModelFaultRegistry.Policy policy) {
        double failureRate = policy.failureRate();
        if (failureRate <= 0.0) {
            return false;
        }
        long mixed = mix64(requestNumber ^ policy.seed());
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

    private String safeThreadName(String value) {
        return value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
