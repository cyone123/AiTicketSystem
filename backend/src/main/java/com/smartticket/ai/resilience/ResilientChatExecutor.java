package com.smartticket.ai.resilience;

import com.smartticket.ai.metrics.ChatMetrics;
import com.smartticket.ai.utils.StreamingReactor;
import com.smartticket.ai.utils.StreamAlreadyStartedException;
import com.smartticket.properties.ModelResilienceProperties;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 为单个模型的流式调用叠加「重试 + 熔断」弹性能力。
 * <p>
 * 操作符顺序：重试在内、熔断在外，因此熔断器观测的是「重试后的最终结果」——
 * 偶发抖动被重试吸收不会计入失败率，持续故障才会真正打开熔断。
 * 熔断打开期间直接抛 CallNotPermittedException 快速失败，交由上层降级。
 */
@Component
public class ResilientChatExecutor {

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final ModelResilienceProperties properties;
    private final ModelResilienceMetrics resilienceMetrics;

    public ResilientChatExecutor(CircuitBreakerRegistry circuitBreakerRegistry,
                                 RetryRegistry retryRegistry,
                                 ModelResilienceProperties properties,
                                 ModelResilienceMetrics resilienceMetrics) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
        this.properties = properties;
        this.resilienceMetrics = resilienceMetrics;
    }

    public Flux<String> execute(String modelId, StreamingChatModel model, List<ChatMessage> messages,
                                ChatMetrics metrics) {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("chat-model-" + modelId);
        Retry retry = retryRegistry.retry("chat-model-" + modelId);
        resilienceMetrics.ensureInstrumented(modelId, circuitBreaker, retry);
        Flux<String> modelFlux = withIdleTimeout(
                StreamingReactor.flex(model, messages, modelId, metrics), modelId);
        return modelFlux
                .transformDeferred(RetryOperator.of(retry))                    // 内层：先重试
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))  // 外层：熔断观测最终结果
                .doOnSubscribe(ignored -> resilienceMetrics.recordExecutionStarted(modelId))
                .doOnComplete(() -> resilienceMetrics.recordExecutionSuccess(modelId))
                .doOnError(ignored -> resilienceMetrics.recordExecutionFailure(modelId))
                .doOnCancel(() -> resilienceMetrics.recordExecutionCancelled(modelId));
    }

    private Flux<String> withIdleTimeout(Flux<String> source, String modelId) {
        long timeoutMs = Math.max(1L, properties.getStreamIdleTimeoutMs());
        return Flux.defer(() -> {
            AtomicBoolean outputStarted = new AtomicBoolean(false);
            return source
                    .doOnNext(ignored -> outputStarted.set(true))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .onErrorMap(TimeoutException.class, error -> {
                        resilienceMetrics.recordTimeout(modelId);
                        if (outputStarted.get()) {
                            return new StreamAlreadyStartedException(error);
                        }
                        return error;
                    });
        });
    }
}
