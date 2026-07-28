package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class RagEvalCaseVO {

    private Long id;
    private Long datasetId;
    private String question;
    private String expectedAnswer;
    private String expectedRoute;
    private String expectedKnowledgeBaseIds;
    private String expectedSourceDocIds;
    private String expectedChunkIds;
    private String category;
    private String difficulty;
    private String tags;
    private Boolean enabled;
    private String reviewStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
