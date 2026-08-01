package com.smartticket.ai.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModelResilienceMetricsTest {

    @Test
    void exposesFallbackCountersAndCanResetExperimentState() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        ModelResilienceMetrics metrics = new ModelResilienceMetrics(registry);

        metrics.recordExecutionStarted("primary");
        metrics.recordExecutionFailure("primary");
        metrics.recordFallback("primary", "default");

        ModelResilienceMetrics.ModelResilienceSnapshot before = metrics.snapshot("primary");
        assertThat(before.circuitBreakerState()).isEqualTo("CLOSED");
        assertThat(before.executionsStarted()).isEqualTo(1);
        assertThat(before.failedExecutions()).isEqualTo(1);
        assertThat(before.fallbackTriggers()).isEqualTo(1);
        assertThat(before.lastFallbackModelId()).isEqualTo("default");

        ModelResilienceMetrics.ModelResilienceSnapshot after = metrics.reset("primary");
        assertThat(after.executionsStarted()).isZero();
        assertThat(after.failedExecutions()).isZero();
        assertThat(after.fallbackTriggers()).isZero();
    }
}
