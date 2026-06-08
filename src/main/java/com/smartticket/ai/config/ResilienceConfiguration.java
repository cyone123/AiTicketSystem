package com.smartticket.ai.config;

import com.smartticket.ai.utils.StreamAlreadyStartedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 模型调用的弹性策略配置。
 * <p>
 * 熔断与重试均以「每个 modelId 一个实例」的方式从 Registry 按名获取，
 * 这样某个模型故障只会熔断它自己，不会牵连其它模型。
 */
@Configuration
public class ResilienceConfiguration {

    /**
     * 熔断器：基于计数滑动窗口，失败率超阈值则打开，30s 后自动半开试探。
     */
    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)          // 至少 5 次调用后才开始计算失败率
                .failureRateThreshold(50f)        // 失败率 >= 50% 打开熔断
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
        return CircuitBreakerRegistry.of(config);
    }

    /**
     * 重试：最多 3 次，指数退避（0.5s 起，×2）。
     * 流已开始输出后的错误（StreamAlreadyStartedException）不重试，避免内容重复。
     */
    @Bean
    public RetryRegistry retryRegistry() {
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(500), 2.0))
                .ignoreExceptions(StreamAlreadyStartedException.class)
                .build();
        return RetryRegistry.of(config);
    }
}
