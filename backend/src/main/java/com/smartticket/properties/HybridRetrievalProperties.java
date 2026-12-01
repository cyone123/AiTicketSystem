package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.hybrid")
public class HybridRetrievalProperties {

    private Strategy strategy = Strategy.HYBRID_RRF;
    private Integer vectorMaxResults = 8;
    private Double vectorMinScore = 0.0;
    private Integer bm25MaxResults = 8;
    /**
     * RRF 输出给后续重排器的候选池大小。该值必须大于等于最终注入上下文的数量，
     * 否则重排器没有额外候选可供筛选。
     */
    private Integer fusionCandidateMaxResults = 12;
    private Integer finalMaxResults = 5;
    private Integer rrfK = 60;
    private FailureMode elasticsearchFailureMode = FailureMode.DEGRADE;
    private FailureMode rerankerFailureMode = FailureMode.DEGRADE;

    public void validateCandidatePool() {
        if (finalMaxResults == null || finalMaxResults < 1) {
            throw new IllegalStateException("rag.hybrid.final-max-results must be at least 1");
        }
        if (fusionCandidateMaxResults == null || fusionCandidateMaxResults < finalMaxResults) {
            throw new IllegalStateException(
                    "rag.hybrid.fusion-candidate-max-results must be greater than or equal to "
                            + "rag.hybrid.final-max-results"
            );
        }
    }

    public enum FailureMode {
        DEGRADE,
        FAIL
    }

    public enum Strategy {
        VECTOR_ONLY,
        BM25_ONLY,
        HYBRID_RRF,
        HYBRID_RERANK;

        public boolean usesVector() {
            return this != BM25_ONLY;
        }

        public boolean usesBm25() {
            return this != VECTOR_ONLY;
        }

        public boolean usesReranker() {
            return this == HYBRID_RERANK;
        }
    }
}
