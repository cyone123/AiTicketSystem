package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalCaseResultDTO {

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
}
