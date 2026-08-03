package com.smartticket.ai.metrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.smartticket.config.BenchmarkExperimentContextFilter;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 单次主对话（一问一答）的响应指标采集器。
 * <p>
 * 指标只在一次对话调用内累积，流结束（正常/异常/取消）时由 {@link #logSummary()} 统一输出一行日志。
 * 回调来自模型 IO 线程，所有读写方法加锁保证可见性。
 */
public class ChatMetrics {

    private static final Logger log = LoggerFactory.getLogger(ChatMetrics.class);
    private static final long UNSET = -1L;

    /** 场景：ONLINE（在线对话） / EVALUATION（离线评测） */
    private final String scene;
    private final String experimentId;
    private final String requestId;
    private final Long userId;
    private final String sessionId;
    /** 请求指定的模型 */
    private final String requestedModelId;
    private final long startNanos = System.nanoTime();
    /** 保证只输出一行汇总日志（complete / error / cancel 只会命中其一，双保险） */
    private final AtomicBoolean logged = new AtomicBoolean(false);

    /** 实际产出内容的模型（降级后为默认模型） */
    private String actualModelId;
    private long memoryLoadNanos;
    private long retrievalNanos;
    /** 最近一次模型调用发起时刻 */
    private long lastAttemptNanos = UNSET;
    private long firstTokenNanos = UNSET;
    /** 首 token 所属那次模型调用的发起时刻，用于剔除重试耗时后的模型侧 TTFT */
    private long firstTokenAttemptNanos = UNSET;
    private long finishNanos = UNSET;
    /** 模型实际调用次数（含重试与降级） */
    private int modelAttempts;
    private int chunkCount;
    private long answerChars;
    private long inputTokens = UNSET;
    private long outputTokens = UNSET;
    private long totalTokens = UNSET;
    private String status = "UNKNOWN";
    private String errorMessage;

    private ChatMetrics(String scene, String requestId, Long userId, String sessionId, String requestedModelId) {
        this.scene = scene;
        this.experimentId = MDC.get(BenchmarkExperimentContextFilter.MDC_KEY);
        this.requestId = requestId;
        this.userId = userId;
        this.sessionId = sessionId;
        this.requestedModelId = requestedModelId;
    }

    public static ChatMetrics forOnlineChat(String requestId, Long userId, String sessionId, String modelId) {
        return new ChatMetrics("ONLINE", requestId, userId, sessionId, modelId);
    }

    public static ChatMetrics forEvaluation(String requestId, Long userId, String sessionId, String modelId) {
        return new ChatMetrics("EVALUATION", requestId, userId, sessionId, modelId);
    }

    /** 上下文（chatMemory）加载耗时 */
    public synchronized void recordMemoryLoad(long elapsedNanos) {
        memoryLoadNanos += Math.max(0, elapsedNanos);
    }

    /** RAG 检索增强耗时（路由判断 + 向量/BM25 召回 + 融合 + 重排） */
    public synchronized void recordRetrieval(long elapsedNanos) {
        retrievalNanos += Math.max(0, elapsedNanos);
    }

    /** 每次真正发起模型流式调用时记录（重试/降级都会再次触发） */
    public synchronized void onModelAttempt(String modelId) {
        modelAttempts++;
        lastAttemptNanos = System.nanoTime();
        actualModelId = modelId;
    }

    /** 模型回吐一个分片：首片即首 token */
    public synchronized void onPartialResponse(int charCount) {
        if (firstTokenNanos == UNSET) {
            firstTokenNanos = System.nanoTime();
            firstTokenAttemptNanos = lastAttemptNanos;
        }
        chunkCount++;
        answerChars += Math.max(0, charCount);
    }

    public synchronized void recordTokenUsage(Integer input, Integer output, Integer total) {
        inputTokens = input == null ? UNSET : input;
        outputTokens = output == null ? UNSET : output;
        totalTokens = total == null ? UNSET : total;
    }

    public synchronized void finish() {
        markFinished("SUCCESS", null);
    }

    public synchronized void fail(Throwable error) {
        markFinished("FAILED", error == null ? null : error.toString());
    }

    /** 客户端中途断开（前端关闭流），流式场景下很常见，单独归类避免污染失败率 */
    public synchronized void cancel() {
        markFinished("CANCELLED", null);
    }

    private void markFinished(String status, String errorMessage) {
        if (finishNanos == UNSET) {
            finishNanos = System.nanoTime();
        }
        this.status = status;
        this.errorMessage = errorMessage;
    }

    /**
     * 输出一行汇总指标日志；同一实例只会输出一次。
     */
    public void logSummary() {
        if (!logged.compareAndSet(false, true)) {
            return;
        }
        String message = "主对话响应指标: experimentId={}, scene={}, requestId={}, userId={}, sessionId={}, requestedModelId={}, "
                + "actualModelId={}, status={}, modelAttempts={}, ttftMs={}, modelTtftMs={}, memoryLoadMs={}, "
                + "retrievalMs={}, generationMs={}, totalMs={}, chunkCount={}, answerChars={}, charsPerSecond={}, "
                + "inputTokens={}, outputTokens={}, totalTokens={}, outputTokensPerSecond={}, errorMessage={}";
        Object[] args;
        boolean failed;
        synchronized (this) {
            failed = "FAILED".equals(status);
            args = new Object[]{
                    experimentId, scene, requestId, userId, sessionId, requestedModelId,
                    actualModelId, status, modelAttempts, getTtftMs(), getModelTtftMs(), toMillis(memoryLoadNanos),
                    toMillis(retrievalNanos), getGenerationMs(), getTotalMs(), chunkCount, answerChars, ratePerSecond(answerChars, getGenerationMs()),
                    nullIfUnset(inputTokens), nullIfUnset(outputTokens), nullIfUnset(totalTokens),
                    ratePerSecond(outputTokens, getGenerationMs()), errorMessage
            };
        }
        if (failed) {
            log.warn(message, args);
        } else {
            log.info(message, args);
        }
    }

    /** 生成不可变快照，供落库等下游使用 */
    public synchronized ChatMetricsSnapshot snapshot() {
        return new ChatMetricsSnapshot(experimentId, requestId, actualModelId, status, modelAttempts,
                getTtftMs(), getModelTtftMs(), getGenerationMs(), getTotalMs());
    }

    /** 端到端首 token 延迟：请求进入本次对话 → 首个 token 产出（含上下文加载、RAG 检索、重试） */
    public synchronized Long getTtftMs() {
        return firstTokenNanos == UNSET ? null : toMillis(firstTokenNanos - startNanos);
    }

    /** 模型侧首 token 延迟：最终成功那次模型调用发起 → 首个 token 产出 */
    public synchronized Long getModelTtftMs() {
        if (firstTokenNanos == UNSET || firstTokenAttemptNanos == UNSET) {
            return null;
        }
        return toMillis(firstTokenNanos - firstTokenAttemptNanos);
    }

    /** 生成阶段耗时：首 token → 流结束 */
    public synchronized Long getGenerationMs() {
        if (firstTokenNanos == UNSET || finishNanos == UNSET) {
            return null;
        }
        return toMillis(finishNanos - firstTokenNanos);
    }

    /** 总耗时：请求进入本次对话 → 流结束 */
    public synchronized Long getTotalMs() {
        return finishNanos == UNSET ? null : toMillis(finishNanos - startNanos);
    }

    private Long nullIfUnset(long value) {
        return value == UNSET ? null : value;
    }

    private String ratePerSecond(long count, Long durationMs) {
        if (count <= 0 || durationMs == null || durationMs <= 0) {
            return null;
        }
        return String.format("%.1f", count * 1000.0 / durationMs);
    }

    private long toMillis(long elapsedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, elapsedNanos));
    }
}
