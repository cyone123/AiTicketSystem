package com.smartticket.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.smartticket.constant.DocumentIngestJobStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 批量索引是异步任务，提交接口返回时文档尚未处理完成。
 * 这里在内存中跟踪一次批量提交产生的任务集合，等所有任务落到终态后，
 * 从任务表读取真实的开始/结束时间，统一输出一条批次维度的指标日志。
 */
@Slf4j
@Service
public class DocumentIngestBatchMetricsService {

    @Resource
    private DocumentIngestJobMapper jobMapper;

    @Resource
    private DocumentIngestionProperties properties;

    private final Map<String, PendingBatch> pendingBatches = new ConcurrentHashMap<>();

    /**
     * 登记一次批量提交，返回批次ID。批次完成后由 {@link #sweepPendingBatches()} 输出耗时指标。
     *
     * @param requestedCount 去重后请求处理的文档数
     * @param jobIds         提交成功的任务ID
     * @param submittedAt    批次提交起始时间，用于计算端到端总耗时
     */
    public String register(int requestedCount, List<Long> jobIds, LocalDateTime submittedAt) {
        String batchId = UUID.randomUUID().toString();
        List<Long> trackedJobIds = jobIds == null
                ? List.of()
                : jobIds.stream().filter(Objects::nonNull).distinct().toList();
        int rejectedCount = Math.max(0, requestedCount - trackedJobIds.size());
        PendingBatch batch = new PendingBatch(
                batchId,
                requestedCount,
                rejectedCount,
                trackedJobIds,
                submittedAt == null ? LocalDateTime.now() : submittedAt
        );

        log.info("文档批量索引提交: batchId={}, requestedCount={}, submittedCount={}, rejectedCount={}",
                batchId, requestedCount, trackedJobIds.size(), rejectedCount);

        if (trackedJobIds.isEmpty()) {
            logBatchMetrics(batch, List.of(), true);
            return batchId;
        }
        evictOverflow();
        pendingBatches.put(batchId, batch);
        return batchId;
    }

    @Scheduled(fixedDelayString = "${rag.ingestion.batch-metrics-poll-delay-ms:5000}")
    public void sweepPendingBatches() {
        if (pendingBatches.isEmpty()) {
            return;
        }
        for (PendingBatch batch : pendingBatches.values()) {
            try {
                settleIfFinished(batch);
            } catch (Exception e) {
                log.warn("文档批量索引指标统计失败, batchId={}", batch.batchId, e);
            }
        }
    }

    int pendingBatchCount() {
        return pendingBatches.size();
    }

    private void settleIfFinished(PendingBatch batch) {
        List<DocumentIngestJob> jobs = jobMapper.selectList(
                Wrappers.<DocumentIngestJob>query().in("id", batch.jobIds)
        );
        boolean settled = jobs.size() == batch.jobIds.size()
                && jobs.stream().allMatch(job -> isTerminal(job.getStatus()));
        boolean expired = !settled && batch.submittedAt
                .plus(Duration.ofMillis(Math.max(1000L, properties.getBatchMetricsTimeoutMs())))
                .isBefore(LocalDateTime.now());
        if (!settled && !expired) {
            return;
        }
        if (pendingBatches.remove(batch.batchId) == null) {
            // 已被并发的一次巡检结算
            return;
        }
        logBatchMetrics(batch, jobs, settled);
    }

    private void logBatchMetrics(PendingBatch batch, List<DocumentIngestJob> jobs, boolean settled) {
        BatchMetricsSnapshot snapshot = summarize(jobs, batch.jobIds.size(), batch.submittedAt);
        String message = "文档批量索引指标: batchId={}, settled={}, requestedCount={}, submittedCount={}, "
                + "rejectedCount={}, successCount={}, failedCount={}, unresolvedCount={}, "
                + "totalDurationMs={}, averageDocumentDurationMs={}, maxDocumentDurationMs={}, "
                + "slowestDocumentId={}, averageQueueWaitMs={}, totalAttemptCount={}";
        Object[] args = {
                batch.batchId,
                settled,
                batch.requestedCount,
                batch.jobIds.size(),
                batch.rejectedCount,
                snapshot.successCount(),
                snapshot.failedCount(),
                snapshot.unresolvedCount(),
                snapshot.totalDurationMs(),
                snapshot.averageDocumentDurationMs(),
                snapshot.maxDocumentDurationMs(),
                snapshot.slowestDocumentId(),
                snapshot.averageQueueWaitMs(),
                snapshot.totalAttemptCount()
        };
        if (settled) {
            log.info(message, args);
        } else {
            log.warn(message + " (超时结算，仍有任务未落终态)", args);
        }
    }

    /**
     * 汇总一个批次的真实耗时指标：单文档耗时取任务的 started_at→finished_at，
     * 总耗时取批次提交到最后一个任务完成的墙钟时间。
     */
    static BatchMetricsSnapshot summarize(List<DocumentIngestJob> jobs, int trackedCount, LocalDateTime submittedAt) {
        int successCount = 0;
        int failedCount = 0;
        long totalDocumentDurationMs = 0;
        long maxDocumentDurationMs = 0;
        Long slowestDocumentId = null;
        long totalQueueWaitMs = 0;
        int queueWaitSamples = 0;
        int measuredCount = 0;
        int totalAttemptCount = 0;
        LocalDateTime lastFinishedAt = null;

        for (DocumentIngestJob job : jobs) {
            if (DocumentIngestJobStatus.SUCCEEDED.equals(job.getStatus())) {
                successCount++;
            } else if (DocumentIngestJobStatus.FAILED.equals(job.getStatus())) {
                failedCount++;
            }
            totalAttemptCount += job.getAttemptCount() == null ? 0 : job.getAttemptCount();

            LocalDateTime startedAt = job.getStartedAt() == null ? job.getCreateTime() : job.getStartedAt();
            if (job.getStartedAt() != null && job.getCreateTime() != null) {
                totalQueueWaitMs += elapsedMs(job.getCreateTime(), job.getStartedAt());
                queueWaitSamples++;
            }
            if (job.getFinishedAt() == null || startedAt == null) {
                continue;
            }
            if (lastFinishedAt == null || job.getFinishedAt().isAfter(lastFinishedAt)) {
                lastFinishedAt = job.getFinishedAt();
            }
            long documentDurationMs = elapsedMs(startedAt, job.getFinishedAt());
            totalDocumentDurationMs += documentDurationMs;
            measuredCount++;
            if (documentDurationMs > maxDocumentDurationMs) {
                maxDocumentDurationMs = documentDurationMs;
                slowestDocumentId = job.getDocumentId();
            }
        }

        return new BatchMetricsSnapshot(
                successCount,
                failedCount,
                trackedCount - successCount - failedCount,
                elapsedMs(submittedAt, lastFinishedAt == null ? LocalDateTime.now() : lastFinishedAt),
                measuredCount == 0 ? 0 : totalDocumentDurationMs / measuredCount,
                maxDocumentDurationMs,
                slowestDocumentId,
                queueWaitSamples == 0 ? 0 : totalQueueWaitMs / queueWaitSamples,
                totalAttemptCount
        );
    }

    record BatchMetricsSnapshot(int successCount,
                                int failedCount,
                                int unresolvedCount,
                                long totalDurationMs,
                                long averageDocumentDurationMs,
                                long maxDocumentDurationMs,
                                Long slowestDocumentId,
                                long averageQueueWaitMs,
                                int totalAttemptCount) {
    }

    /**
     * 批次只在内存中跟踪，超出上限时丢弃最早的批次，避免任务长期不落终态时无界增长。
     */
    private void evictOverflow() {
        int maxTracked = Math.max(1, properties.getBatchMetricsMaxTracked());
        while (pendingBatches.size() >= maxTracked) {
            PendingBatch oldest = pendingBatches.values().stream()
                    .min(Comparator.comparing(batch -> batch.submittedAt))
                    .orElse(null);
            if (oldest == null || pendingBatches.remove(oldest.batchId) == null) {
                return;
            }
            log.warn("文档批量索引指标跟踪超出上限{}，丢弃批次 batchId={}", maxTracked, oldest.batchId);
        }
    }

    private static boolean isTerminal(String status) {
        return DocumentIngestJobStatus.SUCCEEDED.equals(status) || DocumentIngestJobStatus.FAILED.equals(status);
    }

    private static long elapsedMs(LocalDateTime from, LocalDateTime to) {
        return Math.max(0, Duration.between(from, to).toMillis());
    }

    private static final class PendingBatch {

        private final String batchId;
        private final int requestedCount;
        private final int rejectedCount;
        private final List<Long> jobIds;
        private final LocalDateTime submittedAt;

        private PendingBatch(String batchId,
                             int requestedCount,
                             int rejectedCount,
                             List<Long> jobIds,
                             LocalDateTime submittedAt) {
            this.batchId = batchId;
            this.requestedCount = requestedCount;
            this.rejectedCount = rejectedCount;
            this.jobIds = new ArrayList<>(jobIds);
            this.submittedAt = submittedAt;
        }
    }
}
