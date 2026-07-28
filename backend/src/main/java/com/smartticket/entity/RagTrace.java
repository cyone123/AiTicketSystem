package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rag_trace")
public class RagTrace {

    @TableId(value = "id", type = IdType.AUTO)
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
