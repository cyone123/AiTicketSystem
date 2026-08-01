package com.smartticket.ai.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight, dependency-free counters for reproducible resilience experiments.
 * Circuit-breaker state is read from Resilience4j; event counters are kept per model id.
 */
@Component
public class ModelResilienceMetrics {

    private static final String BREAKER_PREFIX = "chat-model-";

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final Map<String, MutableMetrics> metricsByModel = new ConcurrentHashMap<>();
    private final Map<String, Boolean> instrumented = new ConcurrentHashMap<>();

    public ModelResilienceMetrics(CircuitBreakerRegistry circuitBreakerRegistry) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
    }

    public void ensureInstrumented(String modelId, CircuitBreaker circuitBreaker, Retry retry) {
        if (instrumented.putIfAbsent(modelId, Boolean.TRUE) != null) {
            return;
        }
        MutableMetrics metrics = bucket(modelId);
        retry.getEventPublisher().onRetry(event -> metrics.retryEvents.incrementAndGet());
        circuitBreaker.getEventPublisher()
                .onStateTransition(event -> {
                    metrics.stateTransitions.incrementAndGet();
                    metrics.lastTransition = event.getStateTransition().toString();
                    metrics.lastTransitionAt = Instant.now().toString();
                })
                .onCallNotPermitted(event -> metrics.shortCircuitedEvents.incrementAndGet());
    }

    public void recordExecutionStarted(String modelId) {
        bucket(modelId).executionsStarted.incrementAndGet();
    }

    public void recordExecutionSuccess(String modelId) {
        bucket(modelId).successfulExecutions.incrementAndGet();
    }

    public void recordExecutionFailure(String modelId) {
        bucket(modelId).failedExecutions.incrementAndGet();
    }

    public void recordExecutionCancelled(String modelId) {
        bucket(modelId).cancelledExecutions.incrementAndGet();
    }

    public void recordTimeout(String modelId) {
        bucket(modelId).timeoutEvents.incrementAndGet();
    }

    public void recordFallback(String failedModelId, String fallbackModelId) {
        MutableMetrics metrics = bucket(failedModelId);
        metrics.fallbackTriggers.incrementAndGet();
        metrics.lastFallbackModelId = fallbackModelId;
    }

    public List<ModelResilienceSnapshot> snapshots() {
        return circuitBreakerRegistry.getAllCircuitBreakers().stream()
                .map(CircuitBreaker::getName)
                .filter(name -> name.startsWith(BREAKER_PREFIX))
                .map(name -> snapshot(name.substring(BREAKER_PREFIX.length())))
                .sorted(Comparator.comparing(ModelResilienceSnapshot::modelId))
                .toList();
    }

    public ModelResilienceSnapshot snapshot(String modelId) {
        CircuitBreaker breaker = circuitBreakerRegistry.circuitBreaker(BREAKER_PREFIX + modelId);
        CircuitBreaker.Metrics breakerMetrics = breaker.getMetrics();
        MutableMetrics counters = bucket(modelId);
        return new ModelResilienceSnapshot(
                modelId,
                breaker.getState().name(),
                breakerMetrics.getNumberOfBufferedCalls(),
                breakerMetrics.getNumberOfSuccessfulCalls(),
                breakerMetrics.getNumberOfFailedCalls(),
                breakerMetrics.getNumberOfNotPermittedCalls(),
                finiteOrNull(breakerMetrics.getFailureRate()),
                counters.executionsStarted.get(),
                counters.successfulExecutions.get(),
                counters.failedExecutions.get(),
                counters.cancelledExecutions.get(),
                counters.retryEvents.get(),
                counters.timeoutEvents.get(),
                counters.shortCircuitedEvents.get(),
                counters.fallbackTriggers.get(),
                counters.stateTransitions.get(),
                counters.lastTransition,
                counters.lastTransitionAt,
                counters.lastFallbackModelId
        );
    }

    public ModelResilienceSnapshot reset(String modelId) {
        circuitBreakerRegistry.circuitBreaker(BREAKER_PREFIX + modelId).reset();
        bucket(modelId).reset();
        return snapshot(modelId);
    }

    private MutableMetrics bucket(String modelId) {
        return metricsByModel.computeIfAbsent(modelId, ignored -> new MutableMetrics());
    }

    private Double finiteOrNull(float value) {
        return Float.isFinite(value) && value >= 0 ? (double) value : null;
    }

    private static final class MutableMetrics {
        private final AtomicLong executionsStarted = new AtomicLong();
        private final AtomicLong successfulExecutions = new AtomicLong();
        private final AtomicLong failedExecutions = new AtomicLong();
        private final AtomicLong cancelledExecutions = new AtomicLong();
        private final AtomicLong retryEvents = new AtomicLong();
        private final AtomicLong timeoutEvents = new AtomicLong();
        private final AtomicLong shortCircuitedEvents = new AtomicLong();
        private final AtomicLong fallbackTriggers = new AtomicLong();
        private final AtomicLong stateTransitions = new AtomicLong();
        private volatile String lastTransition;
        private volatile String lastTransitionAt;
        private volatile String lastFallbackModelId;

        private void reset() {
            executionsStarted.set(0);
            successfulExecutions.set(0);
            failedExecutions.set(0);
            cancelledExecutions.set(0);
            retryEvents.set(0);
            timeoutEvents.set(0);
            shortCircuitedEvents.set(0);
            fallbackTriggers.set(0);
            stateTransitions.set(0);
            lastTransition = null;
            lastTransitionAt = null;
            lastFallbackModelId = null;
        }
    }

    public record ModelResilienceSnapshot(
            String modelId,
            String circuitBreakerState,
            int bufferedCalls,
            int successfulCalls,
            int failedCalls,
            long notPermittedCalls,
            Double failureRate,
            long executionsStarted,
            long successfulExecutions,
            long failedExecutions,
            long cancelledExecutions,
            long retryEvents,
            long timeoutEvents,
            long shortCircuitedEvents,
            long fallbackTriggers,
            long stateTransitions,
            String lastTransition,
            String lastTransitionAt,
            String lastFallbackModelId
    ) {
    }
}
