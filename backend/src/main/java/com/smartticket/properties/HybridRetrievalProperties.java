package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.hybrid")
public class HybridRetrievalProperties {

    private Integer vectorMaxResults = 8;
    private Double vectorMinScore = 0.0;
    private Integer bm25MaxResults = 8;
    private Integer finalMaxResults = 5;
    private Integer rrfK = 60;
    private FailureMode elasticsearchFailureMode = FailureMode.DEGRADE;
    private FailureMode rerankerFailureMode = FailureMode.DEGRADE;

    public enum FailureMode {
        DEGRADE,
        FAIL
    }
}
