package com.smartticket.ai.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.mock.MockChatModel;
import com.smartticket.ai.router.MultiKnowledgeBaseQueryRouter;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
import com.smartticket.service.KnowledgeBaseService;
import dev.langchain4j.model.chat.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.ClassUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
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
    private final KnowledgeBaseService knowledgeBaseService;
    private final ChatModel routerChatModel;
    private final String routerModelName;

    public RetrievalConfigSnapshotProvider(HybridRetrievalProperties hybrid,
                                           ElasticsearchProperties elasticsearch,
                                           RerankerProperties reranker,
                                           ObjectMapper objectMapper,
                                           KnowledgeBaseService knowledgeBaseService,
                                           ChatModel routerChatModel,
                                           @Value("${langchain4j.open-ai.chat-model.model-name:unknown}")
                                           String routerModelName) {
        this.hybrid = hybrid;
        this.elasticsearch = elasticsearch;
        this.reranker = reranker;
        this.objectMapper = objectMapper;
        this.knowledgeBaseService = knowledgeBaseService;
        this.routerChatModel = routerChatModel;
        this.routerModelName = routerModelName;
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
        snapshot.put("fusionCandidateMaxResults", hybrid.getFusionCandidateMaxResults());
        snapshot.put("finalMaxResults", hybrid.getFinalMaxResults());
        snapshot.put("rrfK", hybrid.getRrfK());
        snapshot.put("elasticsearchFailureMode", hybrid.getElasticsearchFailureMode().name());
        snapshot.put("rerankerRequested", hybrid.getStrategy().usesReranker());
        snapshot.put("rerankerActive", isRerankerActive());
        snapshot.put("rerankerProvider", reranker.getProvider());
        snapshot.put("rerankerModel", reranker.getModelName());
        snapshot.put("rerankerMinScore", reranker.getMinScore());
        snapshot.put("rerankerFailureMode", hybrid.getRerankerFailureMode().name());
        appendRouterSnapshot(snapshot);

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

    private void appendRouterSnapshot(Map<String, Object> snapshot) {
        List<Map<String, Object>> catalog = knowledgeBaseService.listEnabled().stream()
                .map(this::catalogItem)
                .toList();
        snapshot.put("routerSchemaVersion", MultiKnowledgeBaseQueryRouter.ROUTER_SCHEMA_VERSION);
        snapshot.put("routerPromptVersion", MultiKnowledgeBaseQueryRouter.ROUTER_PROMPT_VERSION);
        snapshot.put("routerPromptSha256", MultiKnowledgeBaseQueryRouter.promptSha256());
        snapshot.put("routerModelName",
                routerChatModel instanceof MockChatModel ? "benchmark-mock" : routerModelName);
        snapshot.put("routerModelClass", ClassUtils.getUserClass(routerChatModel).getName());
        snapshot.put("knowledgeBaseCatalog", catalog);
        snapshot.put("knowledgeBaseCatalogSha256", sha256(toCanonicalJson(catalog)));
    }

    private Map<String, Object> catalogItem(KnowledgeBase knowledgeBase) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", knowledgeBase.getId());
        item.put("name", knowledgeBase.getName());
        item.put("description", knowledgeBase.getDescription());
        item.put("status", knowledgeBase.getStatus());
        return item;
    }

    private String toCanonicalJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法序列化知识库目录快照", e);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
