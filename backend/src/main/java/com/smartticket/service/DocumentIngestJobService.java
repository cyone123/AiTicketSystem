package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.constant.DocumentIngestJobPhase;
import com.smartticket.constant.DocumentIngestJobStatus;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.DocumentIngestionProperties;
import com.smartticket.service.impl.RagEvalDatasetServiceImpl;
import com.smartticket.vo.DocumentIngestJobVO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetAddress;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@Slf4j
@Service
public class DocumentIngestJobService {

    @Resource
    private DocumentIngestJobMapper jobMapper;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;

    @Resource
    private EmbeddingStoreIngestorUtils ingestorUtils;

    @Resource
    private DocumentIngestionProperties properties;

    @Resource
    private RagEvalDatasetServiceImpl ragEvalDatasetService;

    @Resource
    @Qualifier("documentIngestExecutor")
    private Executor documentIngestExecutor;

    private final String workerId = buildWorkerId();

    @Transactional(rollbackFor = Exception.class)
    public DocumentIngestJobVO submit(Integer documentId) {
        SourceDocument document = requireIngestibleDocument(documentId);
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
            triggerAsync();
            return toVO(concurrent);
        }

        updateDocumentJobSnapshot(document.getId(), job);
        triggerAsync();
        return toVO(job);
    }

    public DocumentIngestJobVO getJob(Long jobId) {
        DocumentIngestJob job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException("文档处理任务不存在");
        }
        return toVO(job);
    }

    public DocumentIngestJobVO getActiveJob(Integer documentId) {
        SourceDocument document = requireDocument(documentId);
        DocumentIngestJob job = jobMapper.selectActiveByDocumentId(document.getId());
        return job == null ? null : toVO(job);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void processPendingOnStartup() {
        triggerAsync();
    }

    @Scheduled(fixedDelayString = "${rag.ingestion.poll-delay-ms:5000}")
    public void scheduledPoll() {
        triggerAsync();
    }

    public void triggerAsync() {
        try {
            documentIngestExecutor.execute(this::drainClaimableJobs);
        } catch (RejectedExecutionException e) {
            log.warn("Document ingestion executor queue is full; durable jobs will be retried by polling");
        }
    }

    void drainClaimableJobs() {
        LocalDateTime now = LocalDateTime.now();
        List<DocumentIngestJob> candidates = jobMapper.selectClaimableJobs(
                now,
                properties.getRetryLimit(),
                properties.getPollBatchSize()
        );
        for (DocumentIngestJob candidate : candidates) {
            processCandidate(candidate.getId());
        }
    }

    void processCandidate(Long jobId) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime leaseUntil = now.plusSeconds(properties.getLeaseTimeoutSeconds());
        int claimed = jobMapper.claimJob(
                jobId,
                workerId,
                leaseUntil,
                now,
                properties.getRetryLimit(),
                DocumentIngestJobPhase.PARSING
        );
        if (claimed == 0) {
            return;
        }

        DocumentIngestJob job = jobMapper.selectById(jobId);
        if (job == null) {
            return;
        }
        SourceDocument document = sourceDocumentMapper.selectById(job.getDocumentId());
        if (document == null) {
            failJob(job, null, "源文档不存在");
            return;
        }

        markDocumentIngesting(document.getId(), job);
        try {
            ingestorUtils.ingest(document, job, (phase, current, total) -> recordProgress(job.getId(), phase, current, total));
            completeJob(job, document);
        } catch (Exception e) {
            log.error("Document ingestion job failed, jobId={}, documentId={}", job.getId(), job.getDocumentId(), e);
            failJob(job, document, summarize(e));
        }
    }

    public void recordProgress(Long jobId, String phase, int current, int total) {
        LocalDateTime now = LocalDateTime.now();
        jobMapper.update(
                new UpdateWrapper<DocumentIngestJob>()
                        .eq("id", jobId)
                        .set("phase", phase)
                        .set("progress_current", Math.max(0, current))
                        .set("progress_total", Math.max(0, total))
                        .set("lease_until", now.plusSeconds(properties.getLeaseTimeoutSeconds()))
                        .set("update_time", now)
        );
        DocumentIngestJob job = jobMapper.selectById(jobId);
        if (job != null) {
            updateDocumentJobSnapshot(job.getDocumentId(), job);
        }
    }

    private void completeJob(DocumentIngestJob job, SourceDocument document) {
        recordProgress(job.getId(), DocumentIngestJobPhase.PUBLISHING, 1, 1);
        LocalDateTime now = LocalDateTime.now();
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", document.getId())
                        .set("status", SourceDocumentStatus.READY)
                        .set("current_ingest_job_id", job.getId())
                        .set("ready_ingest_version", job.getIngestVersion())
                        .set("ingest_phase", DocumentIngestJobPhase.SUCCEEDED)
                        .set("ingest_progress_current", 1)
                        .set("ingest_progress_total", 1)
                        .set("ingest_error_message", null)
                        .set("update_time", now)
        );
        if (document.getReadyIngestVersion() != null
                && !document.getReadyIngestVersion().isBlank()
                && !document.getReadyIngestVersion().equals(job.getIngestVersion())) {
            recordProgress(job.getId(), DocumentIngestJobPhase.CLEANUP, 1, 1);
            try {
                ingestorUtils.deleteEmbeddingsByVersion(document.getReadyIngestVersion());
            } catch (Exception e) {
                log.warn("Failed to clean previous ingestion version {}, it remains hidden by ready-version filtering",
                        document.getReadyIngestVersion(), e);
            }
        }
        jobMapper.update(
                new UpdateWrapper<DocumentIngestJob>()
                        .eq("id", job.getId())
                        .set("status", DocumentIngestJobStatus.SUCCEEDED)
                        .set("phase", DocumentIngestJobPhase.SUCCEEDED)
                        .set("progress_current", 1)
                        .set("progress_total", 1)
                        .set("lease_owner", null)
                        .set("lease_until", null)
                        .set("error_message", null)
                        .set("active_flag", null)
                        .set("finished_at", now)
                        .set("update_time", now)
        );
        ragEvalDatasetService.markCasesReviewNeededBySourceDocument(Long.valueOf(document.getId()));
    }

    private void failJob(DocumentIngestJob job, SourceDocument document, String errorMessage) {
        ingestorUtils.deleteEmbeddingsByVersion(job.getIngestVersion());
        LocalDateTime now = LocalDateTime.now();
        boolean exhausted = job.getAttemptCount() != null && job.getAttemptCount() >= properties.getRetryLimit();
        if (!exhausted) {
            jobMapper.update(
                    new UpdateWrapper<DocumentIngestJob>()
                            .eq("id", job.getId())
                            .set("status", DocumentIngestJobStatus.RETRY_WAITING)
                            .set("phase", DocumentIngestJobPhase.FAILED)
                            .set("lease_owner", null)
                            .set("lease_until", now.plusSeconds(5))
                            .set("error_message", errorMessage)
                            .set("update_time", now)
            );
            updateDocumentFailureSnapshot(job, document, errorMessage, false);
            return;
        }

        jobMapper.update(
                new UpdateWrapper<DocumentIngestJob>()
                        .eq("id", job.getId())
                        .set("status", DocumentIngestJobStatus.FAILED)
                        .set("phase", DocumentIngestJobPhase.FAILED)
                        .set("lease_owner", null)
                        .set("lease_until", null)
                        .set("error_message", errorMessage)
                        .set("active_flag", null)
                        .set("finished_at", now)
                        .set("update_time", now)
        );
        updateDocumentFailureSnapshot(job, document, errorMessage, true);
    }

    private void updateDocumentFailureSnapshot(DocumentIngestJob job,
                                               SourceDocument document,
                                               String errorMessage,
                                               boolean terminal) {
        if (document == null) {
            return;
        }
        boolean hasPreviousReady = document.getReadyIngestVersion() != null && !document.getReadyIngestVersion().isBlank();
        int status = terminal && !hasPreviousReady ? SourceDocumentStatus.FAILED : document.getStatus();
        if (hasPreviousReady) {
            status = SourceDocumentStatus.READY;
        }
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", document.getId())
                        .set("status", status)
                        .set("current_ingest_job_id", job.getId())
                        .set("ingest_phase", DocumentIngestJobPhase.FAILED)
                        .set("ingest_error_message", errorMessage)
                        .set("update_time", LocalDateTime.now())
        );
    }

    private void markDocumentIngesting(Integer documentId, DocumentIngestJob job) {
        sourceDocumentMapper.update(
                new UpdateWrapper<SourceDocument>()
                        .eq("id", documentId)
                        .set("status", SourceDocumentStatus.INGESTING)
                        .set("current_ingest_job_id", job.getId())
                        .set("ingest_phase", DocumentIngestJobPhase.PARSING)
                        .set("ingest_error_message", null)
                        .set("update_time", LocalDateTime.now())
        );
    }

    private void updateDocumentJobSnapshot(Integer documentId, DocumentIngestJob job) {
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

    private SourceDocument requireIngestibleDocument(Integer documentId) {
        SourceDocument document = requireDocument(documentId);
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

    private SourceDocument requireDocument(Integer documentId) {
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
}
