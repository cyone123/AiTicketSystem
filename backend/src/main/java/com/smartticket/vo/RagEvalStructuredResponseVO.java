package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class RagEvalStructuredResponseVO {

    private String answer;
    private Long traceId;
    private String requestId;
    private String routeDecision;
    private String selectedKnowledgeBaseIds;
    private String retrievedChunkIds;
    private String finalChunkIds;
    private List<RagEvalContextVO> retrievedContexts;
    private List<RagEvalContextVO> finalContexts;
    private String modelId;
    private String fallbackModelId;
    private Long tokenUsage;
    private Long latencyMs;
    private String errorMessage;
}
