package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalCaseDTO {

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
}
