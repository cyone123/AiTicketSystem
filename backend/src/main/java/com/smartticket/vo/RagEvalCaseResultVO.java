package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class RagEvalCaseResultVO {

    private Long id;
    private Long runId;
    private Long caseId;
    private Long traceId;
    private String answer;
    private String metrics;
    private Boolean passFlag;
    private Long latencyMs;
    private Long tokenUsage;
    private String routeDecision;
    private String selectedKnowledgeBaseIds;
    private String retrievedChunkIds;
    private String finalChunkIds;
    private String errorMessage;
    private String reviewStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private RagEvalCaseVO evalCase;
}
