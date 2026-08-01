package com.smartticket.ai.trace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.vo.RagEvalContextVO;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.ContentMetadata;
import lombok.Data;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
public class RagTraceCollector {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final String requestId = UUID.randomUUID().toString();
    private String traceType = "ONLINE";
    private Long userId;
    private String sessionId;
    private Integer messageIndex;
    private String question;
    private String answerPreview;
    private String routeDecision;
    private List<Long> selectedKnowledgeBaseIds = new ArrayList<>();
    private String transformedQuery;
    private String modelId;
    private String fallbackModelId;
    private Long latencyMs;
    private Long tokenUsage;
    private String errorMessage;
    private final List<Map<String, Object>> vectorHits = new ArrayList<>();
    private final List<Map<String, Object>> bm25Hits = new ArrayList<>();
    private final List<Map<String, Object>> fusedHits = new ArrayList<>();
    private final List<String> finalChunkIds = new ArrayList<>();
    private final List<RagEvalContextVO> retrievedContexts = new ArrayList<>();
    private final List<RagEvalContextVO> finalContexts = new ArrayList<>();
    private final Map<String, Object> rerankScores = new LinkedHashMap<>();

    public synchronized void recordRetrieverHits(String retrieverName, String query, List<Content> contents) {
        if (StringUtils.hasText(query)) {
            transformedQuery = query;
        }
        String normalizedRetriever = normalizedRetrieverName(retrieverName);
        List<Map<String, Object>> target = "BM25".equals(normalizedRetriever) ? bm25Hits : vectorHits;
        target.clear();
        retrievedContexts.removeIf(context -> normalizedRetriever.equals(context.getRetriever()));
        for (int i = 0; i < contents.size(); i++) {
            Content content = contents.get(i);
            String chunkId = chunkKey(content);
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("rank", i + 1);
            hit.put("chunkId", chunkId);
            target.add(hit);
            retrievedContexts.add(contextVO(i + 1, content, chunkId, normalizedRetriever));
        }
    }

    public synchronized void recordFusedHits(List<Content> contents) {
        fusedHits.clear();
        finalChunkIds.clear();
        finalContexts.clear();
        for (int i = 0; i < contents.size(); i++) {
            Content content = contents.get(i);
            String chunkId = chunkKey(content);
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("rank", i + 1);
            hit.put("chunkId", chunkId);
            fusedHits.add(hit);
            finalChunkIds.add(chunkId);
            finalContexts.add(contextVO(i + 1, content, chunkId, "FINAL"));
        }
    }

    public synchronized void recordFinalChunks(List<Content> contents) {
        finalChunkIds.clear();
        finalContexts.clear();
        for (int i = 0; i < contents.size(); i++) {
            Content content = contents.get(i);
            String chunkId = chunkKey(content);
            finalChunkIds.add(chunkId);
            finalContexts.add(contextVO(i + 1, content, chunkId, "FINAL"));
        }
    }

    /**
     * 记录重排后真正入选上下文的分数。分数由 LangChain4j 的重排聚合器写入 Content metadata，
     * 此处只读取结果，不会额外调用一次外部 ReRank API。
     */
    public synchronized void recordRerankScores(List<Content> contents) {
        rerankScores.clear();
        for (Content content : contents) {
            Object score = content.metadata().get(ContentMetadata.RERANKED_SCORE);
            if (score instanceof Number number) {
                rerankScores.put(chunkKey(content), number.doubleValue());
            }
        }
    }

    public synchronized String vectorHitsJson() {
        return toJson(vectorHits);
    }

    public synchronized String bm25HitsJson() {
        return toJson(bm25Hits);
    }

    public synchronized String fusedHitsJson() {
        return toJson(fusedHits);
    }

    public synchronized String finalChunkIdsJson() {
        return toJson(finalChunkIds);
    }

    public synchronized String rerankScoresJson() {
        return toJson(rerankScores);
    }

    public String selectedKnowledgeBaseIdsJson() {
        return toJson(selectedKnowledgeBaseIds);
    }

    public synchronized String retrievedChunkIdsJson() {
        return toJson(fusedHits.stream()
                .map(hit -> String.valueOf(hit.get("chunkId")))
                .toList());
    }

    private String normalizedRetrieverName(String retrieverName) {
        if ("BM25".equalsIgnoreCase(retrieverName)) {
            return "BM25";
        }
        return StringUtils.hasText(retrieverName) ? retrieverName.toUpperCase() : "VECTOR";
    }

    private RagEvalContextVO contextVO(int rank, Content content, String chunkId, String retriever) {
        String sourceDocId = content.textSegment().metadata().getString("source_doc_id");
        String chunkIndex = content.textSegment().metadata().getString("chunk_index");
        return RagEvalContextVO.builder()
                .rank(rank)
                .chunkId(chunkId)
                .text(content.textSegment().text())
                .sourceDocId(sourceDocId)
                .chunkIndex(chunkIndex)
                .retriever(retriever)
                .build();
    }

    public static String chunkKey(Content content) {
        String sourceDocId = content.textSegment().metadata().getString("source_doc_id");
        String chunkIndex = content.textSegment().metadata().getString("chunk_index");
        if (sourceDocId != null && chunkIndex != null) {
            return sourceDocId + ":" + chunkIndex;
        }
        return Integer.toHexString(content.textSegment().text().hashCode());
    }

    private String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }
}
