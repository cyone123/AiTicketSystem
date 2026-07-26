package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.smartticket.constant.DocumentIngestJobStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentIngestBatchMetricsServiceTest {

    private static final LocalDateTime SUBMITTED_AT = LocalDateTime.of(2026, 7, 26, 10, 0, 0);

    @Test
    void batchStaysPendingUntilEveryJobReachesTerminalState() {
        DocumentIngestJobMapper jobMapper = mock(DocumentIngestJobMapper.class);
        DocumentIngestBatchMetricsService service = service(jobMapper);
        when(jobMapper.selectList(any())).thenReturn(List.of(
                job(1L, 10L, DocumentIngestJobStatus.SUCCEEDED, 8),
                job(2L, 20L, DocumentIngestJobStatus.RUNNING, null)
        ));

        String batchId = service.register(2, List.of(1L, 2L), LocalDateTime.now());
        service.sweepPendingBatches();

        assertEquals(1, service.pendingBatchCount());
        assertEquals(36, batchId.length());
    }

    @Test
    void stuckBatchIsSettledOnceItExceedsTheMetricsTimeout() {
        DocumentIngestJobMapper jobMapper = mock(DocumentIngestJobMapper.class);
        DocumentIngestBatchMetricsService service = service(jobMapper);
        when(jobMapper.selectList(any())).thenReturn(List.of(
                job(1L, 10L, DocumentIngestJobStatus.SUCCEEDED, 8),
                job(2L, 20L, DocumentIngestJobStatus.RUNNING, null)
        ));

        // 默认超时 2 小时，提交时间早于该窗口
        service.register(2, List.of(1L, 2L), LocalDateTime.now().minusHours(3));
        service.sweepPendingBatches();

        assertEquals(0, service.pendingBatchCount());
    }

    @Test
    void settledBatchIsLoggedAndStopsBeingTracked() {
        DocumentIngestJobMapper jobMapper = mock(DocumentIngestJobMapper.class);
        DocumentIngestBatchMetricsService service = service(jobMapper);
        when(jobMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                job(1L, 10L, DocumentIngestJobStatus.SUCCEEDED, 8),
                job(2L, 20L, DocumentIngestJobStatus.FAILED, 30)
        ));

        service.register(3, List.of(1L, 2L), SUBMITTED_AT);
        service.sweepPendingBatches();

        assertEquals(0, service.pendingBatchCount());
    }

    @Test
    void batchWithoutSubmittedJobsIsSettledImmediately() {
        DocumentIngestBatchMetricsService service = service(mock(DocumentIngestJobMapper.class));

        service.register(2, List.of(), SUBMITTED_AT);

        assertEquals(0, service.pendingBatchCount());
    }

    @Test
    void summarizeComputesRealDocumentDurations() {
        List<DocumentIngestJob> jobs = List.of(
                job(1L, 10L, DocumentIngestJobStatus.SUCCEEDED, 8),
                job(2L, 20L, DocumentIngestJobStatus.SUCCEEDED, 30),
                job(3L, 30L, DocumentIngestJobStatus.FAILED, 4)
        );

        DocumentIngestBatchMetricsService.BatchMetricsSnapshot snapshot =
                DocumentIngestBatchMetricsService.summarize(jobs, 4, SUBMITTED_AT);

        assertEquals(2, snapshot.successCount());
        assertEquals(1, snapshot.failedCount());
        // 4 个任务被跟踪，只有 3 个落到终态
        assertEquals(1, snapshot.unresolvedCount());
        // 每个任务在提交后 2 秒开始，耗时分别为 8s / 30s / 4s
        assertEquals(14_000, snapshot.averageDocumentDurationMs());
        assertEquals(30_000, snapshot.maxDocumentDurationMs());
        assertEquals(20L, snapshot.slowestDocumentId());
        assertEquals(2_000, snapshot.averageQueueWaitMs());
        // 总耗时是提交到最后一个任务完成：2s 排队 + 30s 处理
        assertEquals(32_000, snapshot.totalDurationMs());
        assertEquals(3, snapshot.totalAttemptCount());
    }

    @Test
    void summarizeFallsBackToCreateTimeWhenJobNeverStarted() {
        DocumentIngestJob job = job(1L, 10L, DocumentIngestJobStatus.FAILED, 5);
        job.setStartedAt(null);

        DocumentIngestBatchMetricsService.BatchMetricsSnapshot snapshot =
                DocumentIngestBatchMetricsService.summarize(List.of(job), 1, SUBMITTED_AT);

        // 未真正启动时退化为 create_time→finished_at：2s 排队 + 5s
        assertEquals(7_000, snapshot.averageDocumentDurationMs());
        assertEquals(0, snapshot.averageQueueWaitMs());
    }

    private DocumentIngestBatchMetricsService service(DocumentIngestJobMapper jobMapper) {
        DocumentIngestBatchMetricsService service = new DocumentIngestBatchMetricsService();
        ReflectionTestUtils.setField(service, "jobMapper", jobMapper);
        ReflectionTestUtils.setField(service, "properties", new DocumentIngestionProperties());
        return service;
    }

    private DocumentIngestJob job(Long id, Long documentId, String status, Integer durationSeconds) {
        DocumentIngestJob job = DocumentIngestJob.builder()
                .id(id)
                .documentId(documentId)
                .status(status)
                .attemptCount(1)
                .createTime(SUBMITTED_AT)
                .startedAt(SUBMITTED_AT.plusSeconds(2))
                .build();
        if (durationSeconds != null) {
            job.setFinishedAt(SUBMITTED_AT.plusSeconds(2 + durationSeconds));
        }
        return job;
    }
}
