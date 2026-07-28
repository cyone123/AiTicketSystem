package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class RagTraceVO {

    private Long id;
    private String requestId;
    private String traceType;
    private Long userId;
    private String sessionId;
    private Integer messageIndex;
    private String question;
    private String answerPreview;
    private String routeDecision;
    private String selectedKnowledgeBaseIds;
    private String transformedQuery;
    private String vectorHits;
    private String bm25Hits;
    private String fusedHits;
    private String finalChunkIds;
    private String rerankScores;
    private String modelId;
    private String fallbackModelId;
    private Long latencyMs;
    private Long tokenUsage;
    private String feedback;
    private String errorMessage;
    private Boolean sampled;
    private Boolean evaluationLinked;
    private LocalDateTime createTime;
}
