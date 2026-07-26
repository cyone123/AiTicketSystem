package com.smartticket.ai.resilience;

import com.smartticket.ai.metrics.ChatMetrics;
import com.smartticket.ai.utils.StreamingReactor;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * 为单个模型的流式调用叠加「重试 + 熔断」弹性能力。
 * <p>
 * 操作符顺序：重试在内、熔断在外，因此熔断器观测的是「重试后的最终结果」——
 * 偶发抖动被重试吸收不会计入失败率，持续故障才会真正打开熔断。
 * 熔断打开期间直接抛 CallNotPermittedException 快速失败，交由上层降级。
 */
@Component
public class ResilientChatExecutor {

    @Resource
    private CircuitBreakerRegistry circuitBreakerRegistry;
    @Resource
    private RetryRegistry retryRegistry;

    public Flux<String> execute(String modelId, StreamingChatModel model, List<ChatMessage> messages,
                                ChatMetrics metrics) {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("chat-model-" + modelId);
        Retry retry = retryRegistry.retry("chat-model-" + modelId);
        return StreamingReactor.flex(model, messages, modelId, metrics)
                .transformDeferred(RetryOperator.of(retry))                    // 内层：先重试
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker)); // 外层：熔断观测最终结果
    }
}
