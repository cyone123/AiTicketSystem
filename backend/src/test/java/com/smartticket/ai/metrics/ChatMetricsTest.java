package com.smartticket.ai.metrics;

import com.smartticket.config.BenchmarkExperimentContextFilter;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class ChatMetricsTest {

    @Test
    void capturesExperimentIdWhenMetricsAreCreated() {
        MDC.put(BenchmarkExperimentContextFilter.MDC_KEY, "exp-20260802-a");
        ChatMetrics metrics;
        try {
            metrics = ChatMetrics.forOnlineChat("req-exp", 7L, "88", "qwen-max");
        } finally {
            MDC.remove(BenchmarkExperimentContextFilter.MDC_KEY);
        }

        assertThat(metrics.snapshot().experimentId()).isEqualTo("exp-20260802-a");
    }

    @Test
    void derivesTtftAndTotalDurationAfterFinish() {
        ChatMetrics metrics = ChatMetrics.forOnlineChat("req-1", 7L, "88", "qwen-max");
        metrics.recordMemoryLoad(3_000_000L);
        metrics.recordRetrieval(5_000_000L);
        metrics.onModelAttempt("qwen-max");
        metrics.onPartialResponse(4);
        metrics.onPartialResponse(6);
        metrics.recordTokenUsage(120, 30, 150);
        metrics.finish();

        ChatMetricsSnapshot snapshot = metrics.snapshot();
        assertThat(snapshot.status()).isEqualTo("SUCCESS");
        assertThat(snapshot.actualModelId()).isEqualTo("qwen-max");
        assertThat(snapshot.modelAttempts()).isEqualTo(1);
        assertThat(snapshot.ttftMs()).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(snapshot.modelTtftMs()).isNotNull().isLessThanOrEqualTo(snapshot.ttftMs());
        assertThat(snapshot.generationMs()).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(snapshot.totalMs()).isNotNull().isGreaterThanOrEqualTo(snapshot.ttftMs());
    }

    @Test
    void countsEveryModelAttemptAndKeepsFallbackModelAsActual() throws InterruptedException {
        ChatMetrics metrics = ChatMetrics.forOnlineChat("req-2", 7L, "88", "deepseek");
        metrics.onModelAttempt("deepseek");   // 首次失败
        Thread.sleep(20);
        metrics.onModelAttempt("deepseek");   // 重试失败
        metrics.onModelAttempt("default");    // 降级成功
        metrics.onPartialResponse(3);
        metrics.finish();

        ChatMetricsSnapshot snapshot = metrics.snapshot();
        assertThat(snapshot.modelAttempts()).isEqualTo(3);
        assertThat(snapshot.actualModelId()).isEqualTo("default");
        // 模型侧 TTFT 只算最后一次调用，必须小于含重试等待的端到端 TTFT
        assertThat(snapshot.modelTtftMs()).isLessThanOrEqualTo(snapshot.ttftMs());
        assertThat(snapshot.ttftMs()).isGreaterThanOrEqualTo(20L);
    }

    @Test
    void ttftIsNullWhenNoTokenWasEverProduced() {
        ChatMetrics metrics = ChatMetrics.forOnlineChat("req-3", 7L, "88", "qwen-max");
        metrics.onModelAttempt("qwen-max");
        metrics.finish();

        ChatMetricsSnapshot snapshot = metrics.snapshot();
        assertThat(snapshot.ttftMs()).isNull();
        assertThat(snapshot.modelTtftMs()).isNull();
        assertThat(snapshot.generationMs()).isNull();
        // 总耗时依然可用，落库时不会因为 ttft 缺失而丢整行
        assertThat(snapshot.totalMs()).isNotNull();
    }

    @Test
    void clientAbortIsRecordedAsCancelledRatherThanFailure() {
        ChatMetrics metrics = ChatMetrics.forOnlineChat("req-4", 7L, "88", "qwen-max");
        metrics.onModelAttempt("qwen-max");
        metrics.onPartialResponse(5);
        metrics.cancel();

        assertThat(metrics.snapshot().status()).isEqualTo("CANCELLED");
    }

    @Test
    void unfinishedMetricsExposeNullTotalDuration() {
        ChatMetrics metrics = ChatMetrics.forEvaluation("req-5", null, null, "qwen-max");
        metrics.onModelAttempt("qwen-max");
        metrics.onPartialResponse(2);

        assertThat(metrics.snapshot().totalMs()).isNull();
        assertThat(metrics.snapshot().status()).isEqualTo("UNKNOWN");
    }
}
