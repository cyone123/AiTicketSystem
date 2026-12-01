package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentIngestJob implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long documentId;
    private String status;
    private String phase;
    private Integer attemptCount;
    private Integer progressCurrent;
    private Integer progressTotal;
    private String ingestVersion;
    private String leaseOwner;
    private String leaseToken;
    private LocalDateTime leaseUntil;
    private String parseFingerprint;
    private String parseTaskId;
    private String parseFileId;
    @lombok.ToString.Exclude
    private String parseUploadUrl;
    private Boolean parseUploadCompleted;
    private LocalDateTime parseStartedAt;
    private String parseArtifactPath;
    private String errorMessage;
    private Integer activeFlag;
    private LocalDateTime createTime;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime updateTime;
}
