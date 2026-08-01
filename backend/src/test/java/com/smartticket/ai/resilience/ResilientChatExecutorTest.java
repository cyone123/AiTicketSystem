package com.smartticket.ai.resilience;

import com.smartticket.ai.metrics.ChatMetrics;
import com.smartticket.ai.utils.StreamAlreadyStartedException;
import com.smartticket.properties.ModelResilienceProperties;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResilientChatExecutorTest {

    @Test
    void retriesTimeoutBeforeFirstTokenAndRecordsEveryAttempt() {
        TestFixture fixture = fixture(3);
        ChatMetrics chatMetrics = ChatMetrics.forOnlineChat("req-timeout", 1L, "1", "slow");

        assertThatThrownBy(() -> fixture.executor.execute(
                        "slow", hangingModel(false), List.of(UserMessage.from("hello")), chatMetrics)
                .blockLast())
                .isInstanceOf(RuntimeException.class);

        assertThat(chatMetrics.snapshot().modelAttempts()).isEqualTo(3);
        ModelResilienceMetrics.ModelResilienceSnapshot snapshot = fixture.metrics.snapshot("slow");
        assertThat(snapshot.timeoutEvents()).isEqualTo(3);
        assertThat(snapshot.retryEvents()).isEqualTo(2);
        assertThat(snapshot.failedExecutions()).isEqualTo(1);
    }

    @Test
    void timeoutAfterOutputStartedIsNotRetried() {
        TestFixture fixture = fixture(3);
        ChatMetrics chatMetrics = ChatMetrics.forOnlineChat("req-started", 1L, "1", "slow");

        assertThatThrownBy(() -> fixture.executor.execute(
                        "slow", hangingModel(true), List.of(UserMessage.from("hello")), chatMetrics)
                .blockLast())
                .hasRootCauseInstanceOf(java.util.concurrent.TimeoutException.class)
                .satisfies(error -> assertThat(containsCause(error, StreamAlreadyStartedException.class)).isTrue());

        assertThat(chatMetrics.snapshot().modelAttempts()).isEqualTo(1);
        ModelResilienceMetrics.ModelResilienceSnapshot snapshot = fixture.metrics.snapshot("slow");
        assertThat(snapshot.timeoutEvents()).isEqualTo(1);
        assertThat(snapshot.retryEvents()).isZero();
    }

    private TestFixture fixture(int maxAttempts) {
        CircuitBreakerRegistry circuitBreakers = CircuitBreakerRegistry.ofDefaults();
        RetryRegistry retries = RetryRegistry.of(RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .waitDuration(Duration.ZERO)
                .ignoreExceptions(StreamAlreadyStartedException.class)
                .build());
        ModelResilienceProperties properties = new ModelResilienceProperties();
        properties.setStreamIdleTimeoutMs(20);
        ModelResilienceMetrics metrics = new ModelResilienceMetrics(circuitBreakers);
        return new TestFixture(new ResilientChatExecutor(circuitBreakers, retries, properties, metrics), metrics);
    }

    private StreamingChatModel hangingModel(boolean emitOneToken) {
        return new StreamingChatModel() {
            @Override
            public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
                if (emitOneToken) {
                    handler.onPartialResponse("started");
                }
            }
        };
    }

    private boolean containsCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static final class TestFixture {
        private final ResilientChatExecutor executor;
        private final ModelResilienceMetrics metrics;

        private TestFixture(ResilientChatExecutor executor, ModelResilienceMetrics metrics) {
            this.executor = executor;
            this.metrics = metrics;
        }
    }
}
