package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalRunCreateDTO {

    private Long datasetId;
    private String name;
    private String modelId;
    private String promptSnapshot;
    private String retrievalConfigSnapshot;
    private String evaluatorConfigSnapshot;
    private Long baselineRunId;
}
