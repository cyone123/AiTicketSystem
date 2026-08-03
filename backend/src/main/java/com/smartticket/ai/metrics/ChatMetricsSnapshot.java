package com.smartticket.ai.metrics;

/**
 * 一次对话结束时的指标快照，用于跨切面传递。
 * <p>
 * 用对象而不是散装参数传递，一是后续加指标不用再改切点签名，二是切面 {@code args()} 绑定
 * 遇到 null 实参不会匹配（AspectJ 语义），把可空的 ttft 等包在非空对象里可以规避该坑。
 */
public record ChatMetricsSnapshot(
        String experimentId,
        String requestId,
        String actualModelId,
        String status,
        int modelAttempts,
        Long ttftMs,
        Long modelTtftMs,
        Long generationMs,
        Long totalMs
) {
    public ChatMetricsSnapshot(String requestId,
                               String actualModelId,
                               String status,
                               int modelAttempts,
                               Long ttftMs,
                               Long modelTtftMs,
                               Long generationMs,
                               Long totalMs) {
        this(null, requestId, actualModelId, status, modelAttempts,
                ttftMs, modelTtftMs, generationMs, totalMs);
    }
}
