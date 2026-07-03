package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class RagEvalRunVO {

    private Long id;
    private Long datasetId;
    private Integer datasetVersion;
    private String name;
    private String status;
    private String modelId;
    private String promptSnapshot;
    private String retrievalConfigSnapshot;
    private String evaluatorConfigSnapshot;
    private String workerId;
    private String workerVersion;
    private Long baselineRunId;
    private String aggregateMetrics;
    private String thresholdResult;
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
