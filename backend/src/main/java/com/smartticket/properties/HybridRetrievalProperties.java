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
    private Integer finalMaxResults = 5;
    private Integer rrfK = 60;
    private FailureMode elasticsearchFailureMode = FailureMode.DEGRADE;
    private FailureMode rerankerFailureMode = FailureMode.DEGRADE;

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
