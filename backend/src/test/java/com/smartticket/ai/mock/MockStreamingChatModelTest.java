package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockStreamingChatModelTest {

    @Test
    void streamsConfiguredNumberOfTokensAndCompletes() throws Exception {
        BenchmarkMockProperties properties = properties();
        properties.setTokenCount(3);
        MockStreamingChatModel model = model("default", properties);
        RecordingHandler handler = new RecordingHandler();

        model.doChat(ChatRequest.builder().messages(UserMessage.from("hello")).build(), handler);

        assertTrue(handler.finished.await(2, TimeUnit.SECONDS));
        assertEquals(3, handler.chunks.size());
        assertNotNull(handler.response.get());
        assertEquals(3, handler.response.get().tokenUsage().outputTokenCount());
        assertNull(handler.error.get());
    }

    @Test
    void canFailAfterStreamHasStarted() throws Exception {
        BenchmarkMockProperties properties = properties();
        properties.setTokenCount(4);
        properties.setFailureRate(1.0);
        properties.setFailAfterTokens(1);
        MockStreamingChatModel model = model("fault-injection", properties);
        RecordingHandler handler = new RecordingHandler();

        model.doChat(ChatRequest.builder().messages(UserMessage.from("hello")).build(), handler);

        assertTrue(handler.finished.await(2, TimeUnit.SECONDS));
        assertEquals(1, handler.chunks.size());
        assertNotNull(handler.error.get());
        assertNull(handler.response.get());
    }

    @Test
    void hangLeavesCallbackOpenForOuterTimeout() throws Exception {
        BenchmarkMockProperties properties = properties();
        BenchmarkMockProperties.StreamingModel hanging = new BenchmarkMockProperties.StreamingModel();
        hanging.setHang(true);
        properties.getModels().put("hanging", hanging);
        RecordingHandler handler = new RecordingHandler();

        model("hanging", properties).doChat(
                ChatRequest.builder().messages(UserMessage.from("hello")).build(), handler);

        assertTrue(!handler.finished.await(100, TimeUnit.MILLISECONDS));
        assertNull(handler.response.get());
        assertNull(handler.error.get());
    }

    private MockStreamingChatModel model(String modelId, BenchmarkMockProperties properties) {
        return new MockStreamingChatModel(modelId, new MockModelFaultRegistry(properties));
    }

    private BenchmarkMockProperties properties() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        properties.setFirstTokenDelayMs(0);
        properties.setTokenIntervalMs(0);
        properties.setFailureRate(0);
        return properties;
    }

    private static class RecordingHandler implements StreamingChatResponseHandler {
        private final List<String> chunks = new ArrayList<>();
        private final AtomicReference<ChatResponse> response = new AtomicReference<>();
        private final AtomicReference<Throwable> error = new AtomicReference<>();
        private final CountDownLatch finished = new CountDownLatch(1);

        @Override
        public synchronized void onPartialResponse(String partialResponse) {
            chunks.add(partialResponse);
        }

        @Override
        public void onCompleteResponse(ChatResponse completeResponse) {
            response.set(completeResponse);
            finished.countDown();
        }

        @Override
        public void onError(Throwable throwable) {
            error.set(throwable);
            finished.countDown();
        }
    }
}
