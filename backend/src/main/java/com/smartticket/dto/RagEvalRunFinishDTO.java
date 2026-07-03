package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalRunFinishDTO {

    private String aggregateMetrics;
    private String thresholdResult;
    private String evaluatorConfigSnapshot;
    private String errorMessage;
}
