package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalPromoteTraceDTO {

    private Long traceId;
    private Long datasetId;
    private String expectedAnswer;
    private String expectedRoute;
    private String category;
    private String difficulty;
    private String tags;
}
