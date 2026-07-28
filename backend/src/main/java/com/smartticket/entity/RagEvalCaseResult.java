package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rag_eval_case_result")
public class RagEvalCaseResult {

    @TableId(value = "id", type = IdType.AUTO)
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
}
