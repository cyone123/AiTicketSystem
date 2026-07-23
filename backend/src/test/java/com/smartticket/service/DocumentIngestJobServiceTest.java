package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.constant.DocumentIngestJobStatus;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import com.smartticket.service.impl.RagEvalDatasetServiceImpl;
import com.smartticket.vo.DocumentIngestJobVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentIngestJobServiceTest {

    @Test
    void submitReturnsExistingActiveJobInsteadOfCreatingDuplicate() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob activeJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.sourceDocumentMapper.selectById(7)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7)).thenReturn(activeJob);

        DocumentIngestJobVO result = fixture.service.submit(7);

        assertEquals(activeJob.getId(), result.getId());
        assertEquals(DocumentIngestJobStatus.RUNNING, result.getStatus());
        verify(fixture.jobMapper, never()).insert(any(DocumentIngestJob.class));
    }

    @Test
    void submitCreatesPendingJobAndTriggersWorker() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        when(fixture.sourceDocumentMapper.selectById(7)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7)).thenReturn(null);
        doAnswer(invocation -> {
            DocumentIngestJob job = invocation.getArgument(0);
            job.setId(99L);
            return 1;
        }).when(fixture.jobMapper).insert(any(DocumentIngestJob.class));

        DocumentIngestJobVO result = fixture.service.submit(7);

        assertEquals(99L, result.getId());
        assertEquals(DocumentIngestJobStatus.PENDING, result.getStatus());
        verify(fixture.executor).execute(any(Runnable.class));
        verify(fixture.sourceDocumentMapper).update(any(Wrapper.class));
    }

    @Test
    void submitReturnsConcurrentActiveJobWhenUniqueActiveConstraintWinsRace() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob activeJob = job(DocumentIngestJobStatus.PENDING, 0);
        when(fixture.sourceDocumentMapper.selectById(7)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7)).thenReturn(null, activeJob);
        doThrow(new DuplicateKeyException("duplicate active job"))
                .when(fixture.jobMapper).insert(any(DocumentIngestJob.class));

        DocumentIngestJobVO result = fixture.service.submit(7);

        assertEquals(activeJob.getId(), result.getId());
        assertEquals(DocumentIngestJobStatus.PENDING, result.getStatus());
    }

    @Test
    void processCandidatePublishesReadyVersionAfterSuccessfulIngestion() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.jobMapper.claimJob(eq(3L), any(), any(), any(), eq(3), any())).thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7)).thenReturn(document);

        fixture.service.processCandidate(3L);

        verify(fixture.ragEvalDatasetService).markCasesReviewNeededBySourceDocument(7L);
        verify(fixture.ingestorUtils, never()).deleteEmbeddingsByVersion("staged-v2");
    }

    @Test
    void processCandidateFinalizesFailedJobAfterRetryLimitAndPreservesPreviousReadyDocument() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.READY, "ready-v1");
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 3);
        when(fixture.jobMapper.claimJob(eq(3L), any(), any(), any(), eq(3), any())).thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7)).thenReturn(document);
        doThrow(new IllegalStateException("embedding down")).when(fixture.ingestorUtils)
                .ingest(eq(document), eq(claimedJob), any());

        fixture.service.processCandidate(3L);

        verify(fixture.ingestorUtils).deleteEmbeddingsByVersion("staged-v2");
        verify(fixture.sourceDocumentMapper, org.mockito.Mockito.atLeastOnce()).update(any(Wrapper.class));
    }

    @Test
    void drainClaimableJobsProcessesPendingCandidatesAfterRestart() {
        Fixture fixture = fixture();
        DocumentIngestJob pending = job(DocumentIngestJobStatus.PENDING, 0);
        when(fixture.jobMapper.selectClaimableJobs(any(), eq(3), anyInt())).thenReturn(List.of(pending));
        when(fixture.jobMapper.claimJob(eq(3L), any(), any(), any(), eq(3), any())).thenReturn(0);

        fixture.service.drainClaimableJobs();

        verify(fixture.jobMapper).claimJob(eq(3L), any(), any(), any(), eq(3), any());
    }

    private Fixture fixture() {
        DocumentIngestJobService service = new DocumentIngestJobService();
        DocumentIngestJobMapper jobMapper = mock(DocumentIngestJobMapper.class);
        SourceDocumentMapper sourceDocumentMapper = mock(SourceDocumentMapper.class);
        EmbeddingStoreIngestorUtils ingestorUtils = mock(EmbeddingStoreIngestorUtils.class);
        DocumentIngestionProperties properties = new DocumentIngestionProperties();
        properties.setRetryLimit(3);
        properties.setLeaseTimeoutSeconds(300);
        properties.setPollBatchSize(4);
        RagEvalDatasetServiceImpl ragEvalDatasetService = mock(RagEvalDatasetServiceImpl.class);
        Executor executor = mock(Executor.class);

        ReflectionTestUtils.setField(service, "jobMapper", jobMapper);
        ReflectionTestUtils.setField(service, "sourceDocumentMapper", sourceDocumentMapper);
        ReflectionTestUtils.setField(service, "ingestorUtils", ingestorUtils);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "ragEvalDatasetService", ragEvalDatasetService);
        ReflectionTestUtils.setField(service, "documentIngestExecutor", executor);
        return new Fixture(service, jobMapper, sourceDocumentMapper, ingestorUtils, ragEvalDatasetService, executor);
    }

    private SourceDocument sourceDocument(Integer status, String readyVersion) {
        SourceDocument document = new SourceDocument(7, "handbook.pdf", "stored.pdf", LocalDateTime.now(), status);
        document.setReadyIngestVersion(readyVersion);
        return document;
    }

    private DocumentIngestJob job(String status, int attemptCount) {
        return DocumentIngestJob.builder()
                .id(3L)
                .documentId(7)
                .status(status)
                .phase("PHASE")
                .attemptCount(attemptCount)
                .progressCurrent(0)
                .progressTotal(0)
                .ingestVersion("staged-v2")
                .activeFlag(1)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
    }

    private record Fixture(DocumentIngestJobService service,
                           DocumentIngestJobMapper jobMapper,
                           SourceDocumentMapper sourceDocumentMapper,
                           EmbeddingStoreIngestorUtils ingestorUtils,
                           RagEvalDatasetServiceImpl ragEvalDatasetService,
                           Executor executor) {
    }
}
