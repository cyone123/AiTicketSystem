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

    public synchronized void recordIngestionDuration(long elapsedNanos) {
        ingestionDurationMs = toMillis(elapsedNanos);
    }

    public synchronized void recordParsingDuration(long elapsedNanos) {
        parsingDurationMs += toMillis(elapsedNanos);
    }

    public synchronized void recordPreprocessingDuration(long elapsedNanos) {
        preprocessingDurationMs += toMillis(elapsedNanos);
    }

    public synchronized void recordEmbeddingBatch(long elapsedNanos) {
        embeddingBatchCount++;
        embeddingDurationMs += toMillis(elapsedNanos);
    }

    public synchronized void recordPgVectorWrite(long elapsedNanos) {
        pgVectorWriteBatchCount++;
        pgVectorWriteDurationMs += toMillis(elapsedNanos);
    }

    public synchronized void recordElasticsearchWrite(long elapsedNanos, int batchCount) {
        elasticsearchWriteBatchCount += Math.max(0, batchCount);
        elasticsearchWriteDurationMs += toMillis(elapsedNanos);
    }

    public synchronized long getIngestionDurationMs() {
        return ingestionDurationMs;
    }

    public synchronized long getParsingDurationMs() {
        return parsingDurationMs;
    }

    public synchronized long getPreprocessingDurationMs() {
        return preprocessingDurationMs;
    }

    public synchronized long getEmbeddingDurationMs() {
        return embeddingDurationMs;
    }

    public synchronized long getPgVectorWriteDurationMs() {
        return pgVectorWriteDurationMs;
    }

    public synchronized long getElasticsearchWriteDurationMs() {
        return elasticsearchWriteDurationMs;
    }

    public synchronized int getEmbeddingBatchCount() {
        return embeddingBatchCount;
    }

    public synchronized int getPgVectorWriteBatchCount() {
        return pgVectorWriteBatchCount;
    }

    public synchronized int getElasticsearchWriteBatchCount() {
        return elasticsearchWriteBatchCount;
    }

    public synchronized int getChunkCount() {
        return chunkCount;
    }

    public synchronized void setChunkCount(int chunkCount) {
        this.chunkCount = Math.max(0, chunkCount);
    }

    private long toMillis(long elapsedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, elapsedNanos));
    }
}
