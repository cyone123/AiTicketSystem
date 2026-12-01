package com.smartticket.ai.parsing;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.exception.IngestionLeaseLostException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** All parsing receipts and artifact publications use the same lease fence as ingestion. */
@Component
public class ParseJobStateStore {
    private final DocumentIngestJobMapper mapper;

    public ParseJobStateStore(DocumentIngestJobMapper mapper) {
        this.mapper = mapper;
    }

    public void save(DocumentIngestJob job) {
        int changed = mapper.update(new UpdateWrapper<DocumentIngestJob>()
                .eq("id", job.getId()).eq("status", "RUNNING")
                .eq("lease_owner", job.getLeaseOwner()).eq("lease_token", job.getLeaseToken())
                .set("parse_fingerprint", job.getParseFingerprint())
                .set("parse_task_id", job.getParseTaskId()).set("parse_file_id", job.getParseFileId())
                .set("parse_upload_url", job.getParseUploadUrl())
                .set("parse_upload_completed", job.getParseUploadCompleted())
                .set("parse_started_at", job.getParseStartedAt())
                .set("parse_artifact_path", job.getParseArtifactPath())
                .set("update_time", LocalDateTime.now()));
        if (changed == 0) {
            throw new IngestionLeaseLostException(job.getId());
        }
    }

    public List<DocumentIngestJob> completedArtifacts(Long documentId, String fingerprint) {
        return mapper.selectList(new QueryWrapper<DocumentIngestJob>()
                .eq("document_id", documentId).eq("parse_fingerprint", fingerprint)
                .isNotNull("parse_artifact_path").orderByDesc("id"));
    }
}
