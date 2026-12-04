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
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentIngestJobServiceTest {

    @Test
    void submitReturnsExistingActiveJobInsteadOfCreatingDuplicate() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob activeJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.sourceDocumentMapper.selectByIdForUpdate(7L)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7L)).thenReturn(activeJob);

        DocumentIngestJobVO result = fixture.service.submit(7L);

        assertEquals(activeJob.getId(), result.getId());
        assertEquals(DocumentIngestJobStatus.RUNNING, result.getStatus());
        verify(fixture.jobMapper, never()).insert(any(DocumentIngestJob.class));
    }

    @Test
    void submitCreatesPendingJobWithoutEnqueuingAnotherWorkerLoop() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        when(fixture.sourceDocumentMapper.selectByIdForUpdate(7L)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7L)).thenReturn(null);
        doAnswer(invocation -> {
            DocumentIngestJob job = invocation.getArgument(0);
            job.setId(99L);
            return 1;
        }).when(fixture.jobMapper).insert(any(DocumentIngestJob.class));

        DocumentIngestJobVO result = fixture.service.submit(7L);

        assertEquals(99L, result.getId());
        assertEquals(DocumentIngestJobStatus.PENDING, result.getStatus());
        verify(fixture.executor, never()).execute(any(Runnable.class));
        verify(fixture.sourceDocumentMapper).update(any(Wrapper.class));
    }

    @Test
    void applicationReadyStartsExactlyConfiguredWorkerCount() {
        Fixture fixture = fixture();
        fixture.properties.setWorkerCount(4);

        fixture.service.processPendingOnStartup();
        fixture.service.processPendingOnStartup();

        verify(fixture.executor, times(4)).execute(any(Runnable.class));
    }

    @Test
    void submitReturnsConcurrentActiveJobWhenUniqueActiveConstraintWinsRace() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob activeJob = job(DocumentIngestJobStatus.PENDING, 0);
        when(fixture.sourceDocumentMapper.selectByIdForUpdate(7L)).thenReturn(document);
        when(fixture.jobMapper.selectActiveByDocumentId(7L)).thenReturn(null, activeJob);
        doThrow(new DuplicateKeyException("duplicate active job"))
                .when(fixture.jobMapper).insert(any(DocumentIngestJob.class));

        DocumentIngestJobVO result = fixture.service.submit(7L);

        assertEquals(activeJob.getId(), result.getId());
        assertEquals(DocumentIngestJobStatus.PENDING, result.getStatus());
    }

    @Test
    void processCandidatePublishesReadyVersionAfterSuccessfulFencedIngestion() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        stubSuccessfulClaim(fixture, claimedJob, document);

        fixture.service.processCandidate(3L);

        assertNotNull(claimedJob.getLeaseToken());
        assertFalse(claimedJob.getLeaseToken().isBlank());
        verify(fixture.ragEvalDatasetService).markCasesReviewNeededBySourceDocument(7L);
        verify(fixture.ingestorUtils, never()).deleteEmbeddingsByVersion("staged-v2");
        verify(fixture.transactionTemplate, atLeastOnce()).execute(any());
    }

    @Test
    void heartbeatRenewsLeaseEvenWhenIngestionEmitsNoProgress() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.UPLOADED, null);
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        AtomicReference<Runnable> heartbeat = new AtomicReference<>();
        when(fixture.heartbeatExecutor.scheduleWithFixedDelay(
                any(Runnable.class), anyLong(), anyLong(), any()))
                .thenAnswer(invocation -> {
                    heartbeat.set(invocation.getArgument(0));
                    return fixture.scheduledFuture;
                });
        stubSuccessfulClaim(fixture, claimedJob, document);
        when(fixture.jobMapper.renewLease(eq(3L), anyString(), anyString(), any(), any())).thenReturn(1);
        doAnswer(invocation -> {
            heartbeat.get().run();
            return null;
        }).when(fixture.ingestorUtils).ingest(eq(document), eq(claimedJob), any());

        fixture.service.processCandidate(3L);

        verify(fixture.jobMapper).renewLease(
                eq(3L), eq(claimedJob.getLeaseOwner()), eq(claimedJob.getLeaseToken()), any(), any());
    }

    @Test
    void staleProgressPreventsPublicationAndFailureCleanup() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.READY, "ready-v1");
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.jobMapper.claimJob(eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString()))
                .thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7L)).thenReturn(document);
        when(fixture.jobMapper.update(any(Wrapper.class))).thenReturn(0);

        fixture.service.processCandidate(3L);

        verify(fixture.transactionTemplate, times(1)).execute(any());
        verify(fixture.ingestorUtils, never()).deleteEmbeddingsByVersion(anyString());
        verify(fixture.ragEvalDatasetService, never()).markCasesReviewNeededBySourceDocument(any());
    }

    @Test
    void staleCompletionDoesNotPublishOrCleanPreviousReadyVersion() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.READY, "ready-v1");
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.jobMapper.claimJob(eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString()))
                .thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7L)).thenReturn(document);
        when(fixture.jobMapper.update(any(Wrapper.class))).thenReturn(1, 0);
        when(fixture.sourceDocumentMapper.update(any(Wrapper.class))).thenReturn(1);

        fixture.service.processCandidate(3L);

        verify(fixture.transactionTemplate, times(2)).execute(any());
        verify(fixture.ingestorUtils, never()).deleteEmbeddingsByVersion("ready-v1");
        verify(fixture.ragEvalDatasetService, never()).markCasesReviewNeededBySourceDocument(any());
    }

    @Test
    void processCandidateFinalizesFailedJobAfterRetryLimitAndPreservesPreviousReadyDocument() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.READY, "ready-v1");
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 3);
        stubSuccessfulClaim(fixture, claimedJob, document);
        when(fixture.jobMapper.renewLease(eq(3L), anyString(), anyString(), any(), any())).thenReturn(1);
        doThrow(new IllegalStateException("embedding down")).when(fixture.ingestorUtils)
                .ingest(eq(document), eq(claimedJob), any());

        fixture.service.processCandidate(3L);

        assertEquals(claimedJob.getLeaseToken(), claimedJob.getIngestVersion());
        verify(fixture.ingestorUtils).deleteEmbeddingsByVersion(claimedJob.getIngestVersion());
        verify(fixture.sourceDocumentMapper, atLeastOnce()).update(any(Wrapper.class));
    }

    @Test
    void staleFailedAttemptDoesNotDeleteStagedVersion() {
        Fixture fixture = fixture();
        SourceDocument document = sourceDocument(SourceDocumentStatus.READY, "ready-v1");
        DocumentIngestJob claimedJob = job(DocumentIngestJobStatus.RUNNING, 1);
        when(fixture.jobMapper.claimJob(eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString()))
                .thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7L)).thenReturn(document);
        when(fixture.jobMapper.renewLease(eq(3L), anyString(), anyString(), any(), any())).thenReturn(0);
        doThrow(new IllegalStateException("embedding down")).when(fixture.ingestorUtils)
                .ingest(eq(document), eq(claimedJob), any());

        fixture.service.processCandidate(3L);

        verify(fixture.ingestorUtils, never()).deleteEmbeddingsByVersion(anyString());
    }

    @Test
    void drainClaimableJobsProcessesPendingCandidatesAfterRestart() {
        Fixture fixture = fixture();
        DocumentIngestJob pending = job(DocumentIngestJobStatus.PENDING, 0);
        when(fixture.jobMapper.selectClaimableJobs(any(), eq(3), eq(1)))
                .thenReturn(List.of(pending), List.of());
        when(fixture.jobMapper.claimJob(eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString()))
                .thenReturn(0);

        fixture.service.drainClaimableJobs();

        verify(fixture.jobMapper).claimJob(
                eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString());
    }

    private void stubSuccessfulClaim(Fixture fixture,
                                     DocumentIngestJob claimedJob,
                                     SourceDocument document) {
        when(fixture.jobMapper.claimJob(eq(3L), anyString(), anyString(), any(), any(), eq(3), anyString()))
                .thenReturn(1);
        when(fixture.jobMapper.selectById(3L)).thenReturn(claimedJob);
        when(fixture.sourceDocumentMapper.selectById(7L)).thenReturn(document);
        when(fixture.jobMapper.update(any(Wrapper.class))).thenReturn(1);
        when(fixture.sourceDocumentMapper.update(any(Wrapper.class))).thenReturn(1);
    }

    @SuppressWarnings("unchecked")
    private Fixture fixture() {
        DocumentIngestJobService service = new DocumentIngestJobService();
        DocumentIngestJobMapper jobMapper = mock(DocumentIngestJobMapper.class);
        SourceDocumentMapper sourceDocumentMapper = mock(SourceDocumentMapper.class);
        EmbeddingStoreIngestorUtils ingestorUtils = mock(EmbeddingStoreIngestorUtils.class);
        DocumentIngestionProperties properties = new DocumentIngestionProperties();
        properties.setRetryLimit(3);
        properties.setLeaseTimeoutSeconds(300);
        properties.setWorkerCount(4);
        RagEvalDatasetServiceImpl ragEvalDatasetService = mock(RagEvalDatasetServiceImpl.class);
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        Executor executor = mock(Executor.class);
        ScheduledExecutorService heartbeatExecutor = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> scheduledFuture = mock(ScheduledFuture.class);
        doReturn(scheduledFuture).when(heartbeatExecutor).scheduleWithFixedDelay(
                any(Runnable.class), anyLong(), anyLong(), any());
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });

        ReflectionTestUtils.setField(service, "jobMapper", jobMapper);
        ReflectionTestUtils.setField(service, "sourceDocumentMapper", sourceDocumentMapper);
        ReflectionTestUtils.setField(service, "ingestorUtils", ingestorUtils);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "ragEvalDatasetService", ragEvalDatasetService);
        ReflectionTestUtils.setField(service, "knowledgeBaseService", knowledgeBaseService);
        ReflectionTestUtils.setField(service, "transactionTemplate", transactionTemplate);
        ReflectionTestUtils.setField(service, "documentIngestExecutor", executor);
        ReflectionTestUtils.setField(service, "heartbeatExecutor", heartbeatExecutor);
        return new Fixture(
                service,
                jobMapper,
                sourceDocumentMapper,
                ingestorUtils,
                ragEvalDatasetService,
                properties,
                executor,
                heartbeatExecutor,
                scheduledFuture,
                transactionTemplate
        );
    }

    private SourceDocument sourceDocument(Integer status, String readyVersion) {
        SourceDocument document = new SourceDocument(7L, "handbook.pdf", "stored.pdf", LocalDateTime.now(), status);
        document.setReadyIngestVersion(readyVersion);
        return document;
    }

    private DocumentIngestJob job(String status, int attemptCount) {
        return DocumentIngestJob.builder()
                .id(3L)
                .documentId(7L)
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
                           DocumentIngestionProperties properties,
                           Executor executor,
                           ScheduledExecutorService heartbeatExecutor,
                           ScheduledFuture<?> scheduledFuture,
                           TransactionTemplate transactionTemplate) {
    }
}
