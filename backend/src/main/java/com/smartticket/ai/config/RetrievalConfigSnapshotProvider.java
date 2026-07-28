package com.smartticket.ai.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生成当前运行时真正生效的检索配置快照。
 *
 * <p>快照只包含可复现实验所需的非敏感配置，不接受客户端手工声称的策略。</p>
 */
@Component
public class RetrievalConfigSnapshotProvider {

    private final HybridRetrievalProperties hybrid;
    private final ElasticsearchProperties elasticsearch;
    private final RerankerProperties reranker;
    private final ObjectMapper objectMapper;

    public RetrievalConfigSnapshotProvider(HybridRetrievalProperties hybrid,
                                           ElasticsearchProperties elasticsearch,
                                           RerankerProperties reranker,
                                           ObjectMapper objectMapper) {
        this.hybrid = hybrid;
        this.elasticsearch = elasticsearch;
        this.reranker = reranker;
        this.objectMapper = objectMapper;
    }

    public String currentSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("strategy", hybrid.getStrategy().name());
        snapshot.put("vectorEnabled", hybrid.getStrategy().usesVector());
        snapshot.put("bm25Requested", hybrid.getStrategy().usesBm25());
        snapshot.put("bm25Active", hybrid.getStrategy().usesBm25() && elasticsearch.isEnabled());
        snapshot.put("vectorMaxResults", hybrid.getVectorMaxResults());
        snapshot.put("vectorMinScore", hybrid.getVectorMinScore());
        snapshot.put("bm25MaxResults", hybrid.getBm25MaxResults());
        snapshot.put("finalMaxResults", hybrid.getFinalMaxResults());
        snapshot.put("rrfK", hybrid.getRrfK());
        snapshot.put("elasticsearchFailureMode", hybrid.getElasticsearchFailureMode().name());
        snapshot.put("rerankerRequested", hybrid.getStrategy().usesReranker());
        snapshot.put("rerankerActive", isRerankerActive());
        snapshot.put("rerankerProvider", reranker.getProvider());
        snapshot.put("rerankerModel", reranker.getModelName());
        snapshot.put("rerankerMinScore", reranker.getMinScore());
        snapshot.put("rerankerFailureMode", hybrid.getRerankerFailureMode().name());

        List<String> warnings = new ArrayList<>();
        if (hybrid.getStrategy().usesBm25() && !elasticsearch.isEnabled()) {
            warnings.add("BM25_REQUESTED_BUT_ELASTICSEARCH_DISABLED");
        }
        if (hybrid.getStrategy().usesReranker() && !isRerankerActive()) {
            warnings.add("RERANK_REQUESTED_BUT_NOT_CONFIGURED");
        }
        snapshot.put("warnings", warnings);
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法序列化检索配置快照", e);
        }
    }

    private boolean isRerankerActive() {
        return hybrid.getStrategy().usesReranker()
                && reranker.isEnabled()
                && "cohere".equalsIgnoreCase(reranker.getProvider())
                && StringUtils.hasText(reranker.getApiKey());
    }
}
