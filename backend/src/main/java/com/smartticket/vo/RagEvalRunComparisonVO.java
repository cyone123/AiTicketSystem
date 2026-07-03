package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class RagEvalRunComparisonVO {

    private RagEvalRunVO baseline;
    private RagEvalRunVO candidate;
    private String metricDeltas;
    private List<Long> regressedCaseIds;
    private List<Long> improvedCaseIds;
    private List<Long> routeChangedCaseIds;
}
