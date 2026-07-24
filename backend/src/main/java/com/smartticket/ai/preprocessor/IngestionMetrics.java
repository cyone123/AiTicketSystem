package com.smartticket.ai.preprocessor;

import java.util.concurrent.TimeUnit;

/**
 * 指标仅在一次入库调用内累积，最终由入库入口统一输出。
 */
public class IngestionMetrics {

    private long ingestionDurationMs;
    private long parsingDurationMs;
    private long preprocessingDurationMs;
    private long embeddingDurationMs;
    private long pgVectorWriteDurationMs;
    private long elasticsearchWriteDurationMs;
    private int embeddingBatchCount;
    private int pgVectorWriteBatchCount;
    private int elasticsearchWriteBatchCount;
    private int chunkCount;

    public void recordIngestionDuration(long elapsedNanos) {
        ingestionDurationMs = toMillis(elapsedNanos);
    }

    public void recordParsingDuration(long elapsedNanos) {
        parsingDurationMs += toMillis(elapsedNanos);
    }

    public void recordPreprocessingDuration(long elapsedNanos) {
        preprocessingDurationMs += toMillis(elapsedNanos);
    }

    public void recordEmbeddingBatch(long elapsedNanos) {
        embeddingBatchCount++;
        embeddingDurationMs += toMillis(elapsedNanos);
    }

    public void recordPgVectorWrite(long elapsedNanos) {
        pgVectorWriteBatchCount++;
        pgVectorWriteDurationMs += toMillis(elapsedNanos);
    }

    public void recordElasticsearchWrite(long elapsedNanos, int batchCount) {
        elasticsearchWriteBatchCount += Math.max(0, batchCount);
        elasticsearchWriteDurationMs += toMillis(elapsedNanos);
    }

    public long getIngestionDurationMs() {
        return ingestionDurationMs;
    }

    public long getParsingDurationMs() {
        return parsingDurationMs;
    }

    public long getPreprocessingDurationMs() {
        return preprocessingDurationMs;
    }

    public long getEmbeddingDurationMs() {
        return embeddingDurationMs;
    }

    public long getPgVectorWriteDurationMs() {
        return pgVectorWriteDurationMs;
    }

    public long getElasticsearchWriteDurationMs() {
        return elasticsearchWriteDurationMs;
    }

    public int getEmbeddingBatchCount() {
        return embeddingBatchCount;
    }

    public int getPgVectorWriteBatchCount() {
        return pgVectorWriteBatchCount;
    }

    public int getElasticsearchWriteBatchCount() {
        return elasticsearchWriteBatchCount;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(int chunkCount) {
        this.chunkCount = Math.max(0, chunkCount);
    }

    private long toMillis(long elapsedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, elapsedNanos));
    }
}
