package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.hybrid")
public class HybridRetrievalProperties {

    /**
     * 当前真正生效的检索策略。默认 VECTOR_ONLY 与 Elasticsearch 默认关闭的运行配置保持一致，
     * 避免配置名写着 Hybrid、实际却静默退化为纯向量。
     */
    private Strategy strategy = Strategy.VECTOR_ONLY;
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
