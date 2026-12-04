package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.ai.preprocessor.ThrottledProgressReporter;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.constant.DocumentIngestJobPhase;
import com.smartticket.constant.DocumentIngestJobStatus;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.exception.IngestionLeaseLostException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import com.smartticket.service.impl.RagEvalDatasetServiceImpl;
import com.smartticket.vo.DocumentIngestJobVO;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.InetAddress;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
@Service
public class DocumentIngestJobService {

    @Resource
    private DocumentIngestJobMapper jobMapper;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;
    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private EmbeddingStoreIngestorUtils ingestorUtils;

    @Resource
    private DocumentIngestionProperties properties;

    @Resource
    private RagEvalDatasetServiceImpl ragEvalDatasetService;

    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    @Qualifier("documentIngestExecutor")
    private Executor documentIngestExecutor;

    @Resource
    @Qualifier("documentIngestHeartbeatExecutor")
    private ScheduledExecutorService heartbeatExecutor;

    private final String workerId = buildWorkerId();
    private final AtomicBoolean workersStarted = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final ReentrantLock workLock = new ReentrantLock();
    private final Condition workAvailable = workLock.newCondition();

    @Transactional(rollbackFor = Exception.class)
    public DocumentIngestJobVO submit(Long documentId) {
        SourceDocument document = requireIngestibleDocument(documentId);
        knowledgeBaseService.requireEnabled(document.getKnowledgeBaseId());
        DocumentIngestJob activeJob = jobMapper.selectActiveByDocumentId(document.getId());
        if (activeJob != null) {
            triggerAsync();
            return toVO(activeJob);
        }

        DocumentIngestJob job = DocumentIngestJob.builder()
                .documentId(document.getId())
                .status(DocumentIngestJobStatus.PENDING)
                .phase(DocumentIngestJobPhase.SUBMITTED)
                .attemptCount(0)
                .progressCurrent(0)
                .progressTotal(0)
                .ingestVersion(UUID.randomUUID().toString())
                .activeFlag(1)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        try {
            jobMapper.insert(job);
        } catch (DuplicateKeyException e) {
            DocumentIngestJob concurrent = jobMapper.selectActiveByDocumentId(document.getId());
            if (concurrent == null) {
                throw e;
            }
            triggerAfterCommit();
            return toVO(concurrent);
        }

        updateDocumentJobSnapshot(document.getId(), job);
        triggerAfterCommit();
        return toVO(job);
    }

    public DocumentIngestJobVO getJob(Long jobId) {
        DocumentIngestJob job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException("文档处理任务不存在");
        }
        return toVO(job);
    }

    public DocumentIngestJobVO getActiveJob(Long documentId) {
        SourceDocument document = requireDocument(documentId);
        DocumentIngestJob job = jobMapper.selectActiveByDocumentId(document.getId());
        return job == null ? null : toVO(job);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void processPendingOnStartup() {
        if (!workersStarted.compareAndSet(false, true)) {
            triggerAsync();
            return;
        }

        int workerCount = Math.max(1, properties.getWorkerCount());
        for (int i = 0; i < workerCount; i++) {
            try {
                documentIngestExecutor.execute(this::workerLoop);
            } catch (RejectedExecutionException e) {
                log.error("Failed to start document ingestion worker {} of {}", i + 1, workerCount, e);
                throw e;
            }
        }
        triggerAsync();
    }

    @Scheduled(fixedDelayString = "${rag.ingestion.poll-delay-ms:5000}")
    public void scheduledPoll() {
        triggerAsync();
    }

    public void triggerAsync() {
        workLock.lock();
        try {
            workAvailable.signalAll();
        } finally {
            workLock.unlock();
        }
    }

    @PreDestroy
    public void stopWorkers() {
        running.set(false);
        triggerAsync();
    }

    void workerLoop() {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                if (!processNextClaimableJob()) {
                    awaitWork();
                }
            } catch (Exception e) {
                log.error("Document ingestion worker loop failed", e);
                awaitWork();
            }
        }
    }

    void drainClaimableJobs() {
        while (processNextClaimableJob()) {
            // Drain synchronously for focused tests and operational fallback.
        }
    }

    boolean processNextClaimableJob() {
        List<DocumentIngestJob> candidates = jobMapper.selectClaimableJobs(
                LocalDateTime.now(),
                properties.getRetryLimit(),
                1
        );
        if (candidates.isEmpty()) {
            return false;
        }
        processCandidate(candidates.get(0).getId());
        return true;
    }

    boolean processCandidate(Long jobId) {
        LocalDateTime now = LocalDateTime.now();
        String leaseToken = UUID.randomUUID().toString();
        LocalDateTime leaseUntil = now.plusSeconds(properties.getLeaseTimeoutSeconds());
        int claimed = jobMapper.claimJob(
                jobId,
                workerId,
                leaseToken,
                leaseUntil,
                now,
                properties.getRetryLimit(),
                DocumentIngestJobPhase.PARSING
        );
        if (claimed == 0) {
            return false;
        }

        DocumentIngestJob job = jobMapper.selectById(jobId);
        if (job == null) {
            return true;
        }
        job.setLeaseOwner(workerId);
        job.setLeaseToken(leaseToken);
        job.setIngestVersion(leaseToken);

        LeaseGuard leaseGuard = startHeartbeat(job);
        SourceDocument document = sourceDocumentMapper.selectById(job.getDocumentId());
        try (leaseGuard) {
            if (document == null) {
                failJob(job, null, "源文档不存在");
                return true;
            }

            try {
                markDocumentIngesting(document.getId(), job);
                IngestionProgressReporter progressReporter = throttledReporter(job, leaseGuard);
                ingestorUtils.ingest(document, job, progressReporter);
                leaseGuard.assertOwned();
                progressReporter.report(DocumentIngestJobPhase.PUBLISHING, 1, 1);
                completeJob(job, document);
                cleanupPreviousVersion(job, document);
                markEvaluationCasesReviewNeeded(document);
            } catch (Exception e) {
                if (leaseGuard.isLost() || causedByLostLease(e)) {
                    log.warn("Document ingestion lease lost; stale attempt stopped, jobId={}, documentId={}",
                            job.getId(), job.getDocumentId());
                    return true;
                }
                log.error("Document ingestion job failed, jobId={}, documentId={}",
                        job.getId(), job.getDocumentId(), e);
                failJob(job, document, summarize(e));
            }
        }
        return true;
    }

    void recordProgress(DocumentIngestJob job, String phase, int current, int total) {
        LocalDateTime now = LocalDateTime.now();
        Boolean persisted = transactionTemplate.execute(status -> {
            int updated = jobMapper.update(
                    fencedUpdate(job)
                            .set("phase", phase)
                            .set("progress_current", Math.max(0, current))
                            .set("progress_total", Math.max(0, total))
                            .set("update_time", now)
            );
            if (updated == 0) {
                status.setRollbackOnly();
                return false;
            }

            sourceDocumentMapper.update(
                    new UpdateWrapper<SourceDocument>()
                            .eq("id", job.getDocumentId())
                            .eq("current_ingest_job_id", job.getId())
                            .set("ingest_phase", phase)
                            .set("ingest_progress_current", Math.max(0, current))
                            .set("ingest_progress_total", Math.max(0, total))
                            .set("ingest_error_message", null)
                            .set("update_time", now)
            );
            return true;
        });
        if (!Boolean.TRUE.equals(persisted)) {
            throw new IngestionLeaseLostException(job.getId());
        }
    }

    private IngestionProgressReporter throttledReporter(DocumentIngestJob job, LeaseGuard leaseGuard) {
        IngestionProgressReporter persistentReporter = new IngestionProgressReporter() {
            @Override
            public void assertOwned() {
                leaseGuard.assertOwned();
            }

            @Override
            public void report(String phase, int current, int total) {
                assertOwned();
                try {
                    recordProgress(job, phase, current, total);
                } catch (IngestionLeaseLostException e) {
                    leaseGuard.markLost();
                    throw e;
                }
            }
        };
        return new ThrottledProgressReporter(
                persistentReporter,
                properties.getProgressMinIntervalMs(),
                properties.getProgressMinPercent()
        );
    }

    private LeaseGuard startHeartbeat(DocumentIngestJob job) {
        LeaseGuard guard = new LeaseGuard(job.getId());
        long intervalSeconds = heartbeatIntervalSeconds();
        ScheduledFuture<?> future = heartbeatExecutor.scheduleWithFixedDelay(
                () -> renewHeartbeat(job, guard),
                intervalSeconds,
                intervalSeconds,
                TimeUnit.SECONDS
        );
        guard.attach(future);
        return guard;
    }

    private void renewHeartbeat(DocumentIngestJob job, LeaseGuard guard) {
        if (guard.isLost()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            int updated = jobMapper.renewLease(
                    job.getId(),
                    job.getLeaseOwner(),
                    job.getLeaseToken(),
                    now.plusSeconds(properties.getLeaseTimeoutSeconds()),
                    now
            );
            if (updated == 0) {
                guard.markLost();
            }
        } catch (Exception e) {
            log.warn("Failed to renew document ingestion lease, jobId={}", job.getId(), e);
        }
    }

    private long heartbeatIntervalSeconds() {
        int leaseTimeout = Math.max(3, properties.getLeaseTimeoutSeconds());
        int configured = Math.max(1, properties.getHeartbeatIntervalSeconds());
        return Math.min(configured, Math.max(1, leaseTimeout / 3));
    }

    private void completeJob(DocumentIngestJob job, SourceDocument document) {
        LocalDateTime now = LocalDateTime.now();
        Boolean published = transactionTemplate.execute(status -> {
            int jobUpdated = jobMapper.update(
                    fencedUpdate(job)
                            .set("status", DocumentIngestJobStatus.SUCCEEDED)
                            .set("phase", DocumentIngestJobPhase.SUCCEEDED)
                            .set("progress_current", 1)
                            .set("progress_total", 1)
                            .set("lease_owner", null)
                            .set("lease_token", null)
                            .set("lease_until", null)
                            .set("error_message", null)
                            .set("active_flag", null)
                            .set("finished_at", now)
                            .set("update_time", now)
            );
            if (jobUpdated == 0) {
                status.setRollbackOnly();
                return false;
            }

            int documentUpdated = sourceDocumentMapper.update(
                    new UpdateWrapper<SourceDocument>()
                            .eq("id", document.getId())
                            .eq("current_ingest_job_id", job.getId())
                            .set("status", SourceDocumentStatus.READY)
                            .set("ready_ingest_version", job.getIngestVersion())
                            .set("ingest_phase", DocumentIngestJobPhase.SUCCEEDED)
                            .set("ingest_progress_current", 1)
                            .set("ingest_progress_total", 1)
                            .set("ingest_error_message", null)
                            .set("update_time", now)
            );
            if (documentUpdated == 0) {
                throw new IllegalStateException("源文档状态已变化，无法发布索引版本");
            }
            return true;
        });
        if (!Boolean.TRUE.equals(published)) {
            throw new IngestionLeaseLostException(job.getId());
        }
    }

    private void cleanupPreviousVersion(DocumentIngestJob job, SourceDocument document) {
        if (document.getReadyIngestVersion() == null
                || document.getReadyIngestVersion().isBlank()
                || document.getReadyIngestVersion().equals(job.getIngestVersion())) {
            return;
        }
        try {
            ingestorUtils.deleteEmbeddingsByVersion(document.getReadyIngestVersion());
        } catch (Exception e) {
            log.warn("Failed to clean previous ingestion version {}; it remains hidden by ready-version filtering",
                    document.getReadyIngestVersion(), e);
        }
    }

    private void markEvaluationCasesReviewNeeded(SourceDocument document) {
        try {
            ragEvalDatasetService.markCasesReviewNeededBySourceDocument(document.getId());
        } catch (Exception e) {
            log.warn("Failed to mark RAG evaluation cases review-needed, documentId={}", document.getId(), e);
        }
    }

    private void failJob(DocumentIngestJob job, SourceDocument document, String errorMessage) {
        LocalDateTime heartbeatAt = LocalDateTime.now();
        int owned = jobMapper.renewLease(
                job.getId(),
                job.getLeaseOwner(),
                job.getLeaseToken(),
                heartbeatAt.plusSeconds(properties.getLeaseTimeoutSeconds()),
                heartbeatAt
        );
        if (owned == 0) {
            log.warn("Skipping failure transition for stale ingestion attempt, jobId={}", job.getId());
            return;
        }

        try {
            ingestorUtils.deleteEmbeddingsByVersion(job.getIngestVersion());
        } catch (Exception cleanupError) {
            log.warn("Failed to clean staged ingestion version {}, continuing failure transition",
                    job.getIngestVersion(), cleanupError);
        }

        LocalDateTime now = LocalDateTime.now();
        boolean exhausted = job.getAttemptCount() != null
                && job.getAttemptCount() >= properties.getRetryLimit();
        Boolean transitioned = transactionTemplate.execute(status -> {
            UpdateWrapper<DocumentIngestJob> update = fencedUpdate(job)
                    .set("phase", DocumentIngestJobPhase.FAILED)
                    .set("lease_owner", null)
                    .set("lease_token", null)
                    .set("error_message", errorMessage)
                    .set("update_time", now);
            if (exhausted) {
                update.set("status", DocumentIngestJobStatus.FAILED)
                        .set("lease_until", null)
                        .set("active_flag", null)
                        .set("finished_at", now);
            } else {
                update.set("status", DocumentIngestJobStatus.RETRY_WAITING)
                        .set("lease_until", now.plusSeconds(5));
            }

            int updated = jobMapper.update(update);
            if (updated == 0) {
                status.setRollbackOnly();
                return false;
            }
            updateDocumentFailureSnapshot(job, document, errorMessage, exhausted);
            return true;
        });
        if (!Boolean.TRUE.equals(transitioned)) {
            log.warn("Failure transition lost its ingestion fence, jobId={}", job.getId());
            return;
        }
        triggerAsync();
    }

    private UpdateWrapper<DocumentIngestJob> fencedUpdate(DocumentIngestJob job) {
        return new UpdateWrapper<DocumentIngestJob>()
                .eq("id", job.getId())
                .eq("status", DocumentIngestJobStatus.RUNNING)
                .eq("lease_owner", job.getLeaseOwner())
                .eq("lease_token", job.getLeaseToken());
    }

    private void updateDocumentFailureSnapshot(DocumentIngestJob job,
                                               SourceDocument document,
                                               String errorMessage,
                                               boolean terminal) {
        if (document == null) {
            return;
        }
        boolean hasPreviousReady = document.getReadyIngestVersion() != null
                && !document.getReadyIngestVersion().isBlank();
        int status = terminal && !hasPreviousReady ? SourceDocumentStatus.FAILED : document.getStatus();
        if (hasPreviousReady) {
            status = SourceDocumentStatus.READY;
        }
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", document.getId())
                        .eq("current_ingest_job_id", job.getId())
                        .set("status", status)
                        .set("ingest_phase", DocumentIngestJobPhase.FAILED)
                        .set("ingest_error_message", errorMessage)
                        .set("update_time", LocalDateTime.now())
        );
    }

    private void markDocumentIngesting(Long documentId, DocumentIngestJob job) {
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", documentId)
                        .eq("current_ingest_job_id", job.getId())
                        .set("status", SourceDocumentStatus.INGESTING)
                        .set("ingest_phase", DocumentIngestJobPhase.PARSING)
                        .set("ingest_error_message", null)
                        .set("update_time", LocalDateTime.now())
        );
    }

    private void updateDocumentJobSnapshot(Long documentId, DocumentIngestJob job) {
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", documentId)
                        .set("current_ingest_job_id", job.getId())
                        .set("ingest_phase", job.getPhase())
                        .set("ingest_progress_current", zeroIfNull(job.getProgressCurrent()))
                        .set("ingest_progress_total", zeroIfNull(job.getProgressTotal()))
                        .set("ingest_error_message", job.getErrorMessage())
                        .set("update_time", LocalDateTime.now())
        );
    }

    private SourceDocument requireIngestibleDocument(Long documentId) {
        if (documentId == null) {
            throw new BusinessException("文档ID不能为空");
        }
        SourceDocument document = sourceDocumentMapper.selectByIdForUpdate(documentId);
        if (document == null) {
            throw new BusinessException("源文档不存在");
        }
        Integer status = document.getStatus();
        if (status == null
                || (status != SourceDocumentStatus.UPLOADED
                && status != SourceDocumentStatus.READY
                && status != SourceDocumentStatus.FAILED
                && status != SourceDocumentStatus.INGESTING)) {
            throw new BusinessException("当前文档状态不支持处理");
        }
        if (status == SourceDocumentStatus.INGESTING && jobMapper.selectActiveByDocumentId(documentId) == null) {
            throw new BusinessException("文档正在处理中，请稍后刷新");
        }
        return document;
    }

    private SourceDocument requireDocument(Long documentId) {
        if (documentId == null) {
            throw new BusinessException("文档ID不能为空");
        }
        SourceDocument document = sourceDocumentMapper.selectById(documentId);
        if (document == null) {
            throw new BusinessException("源文档不存在");
        }
        return document;
    }

    public DocumentIngestJobVO toVO(DocumentIngestJob job) {
        if (job == null) {
            return null;
        }
        return DocumentIngestJobVO.builder()
                .id(job.getId())
                .documentId(job.getDocumentId())
                .status(job.getStatus())
                .phase(job.getPhase())
                .attemptCount(zeroIfNull(job.getAttemptCount()))
                .progressCurrent(zeroIfNull(job.getProgressCurrent()))
                .progressTotal(zeroIfNull(job.getProgressTotal()))
                .ingestVersion(job.getIngestVersion())
                .errorMessage(job.getErrorMessage())
                .createTime(job.getCreateTime())
                .startedAt(job.getStartedAt())
                .finishedAt(job.getFinishedAt())
                .updateTime(job.getUpdateTime())
                .build();
    }

    private void awaitWork() {
        workLock.lock();
        try {
            if (running.get()) {
                workAvailable.await(Math.max(100, properties.getPollDelayMs()), TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            workLock.unlock();
        }
    }

    private void triggerAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            triggerAsync();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                triggerAsync();
            }
        });
    }

    private boolean causedByLostLease(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof IngestionLeaseLostException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private int zeroIfNull(Integer value) {
        return value == null ? 0 : value;
    }

    private String summarize(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    private String buildWorkerId() {
        try {
            return InetAddress.getLocalHost().getHostName() + "-" + UUID.randomUUID();
        } catch (Exception e) {
            return "document-ingest-" + UUID.randomUUID();
        }
    }

    private static final class LeaseGuard implements AutoCloseable {

        private final Long jobId;
        private final AtomicBoolean lost = new AtomicBoolean();
        private volatile ScheduledFuture<?> future;

        private LeaseGuard(Long jobId) {
            this.jobId = jobId;
        }

        private void attach(ScheduledFuture<?> future) {
            this.future = future;
        }

        private void markLost() {
            lost.set(true);
        }

        private boolean isLost() {
            return lost.get();
        }

        private void assertOwned() {
            if (isLost()) {
                throw new IngestionLeaseLostException(jobId);
            }
        }

        @Override
        public void close() {
            ScheduledFuture<?> current = future;
            if (current != null) {
                current.cancel(false);
            }
        }
    }

}
