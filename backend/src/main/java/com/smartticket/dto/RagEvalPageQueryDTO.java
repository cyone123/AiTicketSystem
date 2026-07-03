package com.smartticket.dto;

import lombok.Data;

@Data
public class RagEvalPageQueryDTO {

    private Integer pageSize = 10;
    private Integer currentPage = 1;
    private Long datasetId;
    private Long runId;
    private String status;
    private String reviewStatus;
}
