package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalEvaluateDTO {

    private Long runId;
    private Long caseId;
    private String question;
    private String systemPrompt;
    private String modelId;
    private String sessionId;
}
