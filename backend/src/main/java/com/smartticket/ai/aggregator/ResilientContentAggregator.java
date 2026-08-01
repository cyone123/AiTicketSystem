package com.smartticket.ai.aggregator;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.query.Query;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class ResilientContentAggregator implements ContentAggregator {

    private final ContentAggregator fusionAggregator;
    private final ContentAggregator rerankingAggregator;
    private final HybridRetrievalProperties properties;

    public ResilientContentAggregator(ContentAggregator fusionAggregator,
                                      ContentAggregator rerankingAggregator,
                                      HybridRetrievalProperties properties) {
        this.fusionAggregator = fusionAggregator;
        this.rerankingAggregator = rerankingAggregator;
        this.properties = properties;
    }

    @Override
    public List<Content> aggregate(Map<Query, Collection<List<Content>>> queryToContents) {
        List<Content> fusedCandidates = fusionAggregator.aggregate(queryToContents);
        List<Content> fallback = finalCandidates(fusedCandidates);
        if (rerankingAggregator == null || fusedCandidates.isEmpty()) {
            recordRerankScores(List.of());
            recordFinal(fallback);
            return fallback;
        }

        try {
            Map<Query, Collection<List<Content>>> rerankingInput =
                    rerankingInput(queryToContents, fusedCandidates);
            List<Content> reranked = rerankingAggregator.aggregate(rerankingInput);
            List<Content> selected = finalCandidates(reranked);
            recordRerankScores(selected);
            recordFinal(selected);
            log.info("Reranker selected {} final candidates", selected.size());
            return selected;
        } catch (Exception e) {
            if (properties.getRerankerFailureMode() == HybridRetrievalProperties.FailureMode.DEGRADE) {
                log.warn("Reranker failed, falling back to RRF fused candidates: {}", e.toString());
                recordRerankScores(List.of());
                recordFinal(fallback);
                return fallback;
            }
            throw e;
        }
    }

    private Map<Query, Collection<List<Content>>> rerankingInput(
            Map<Query, Collection<List<Content>>> originalInput,
            List<Content> fusedCandidates) {
        Map<Query, Collection<List<Content>>> rerankingInput = new LinkedHashMap<>();
        originalInput.keySet().forEach(query -> rerankingInput.put(query, List.of(fusedCandidates)));
        return rerankingInput;
    }

    private List<Content> finalCandidates(List<Content> contents) {
        return contents.stream()
                .limit(properties.getFinalMaxResults())
                .toList();
    }

    private void recordFinal(List<Content> contents) {
        RagTraceCollector collector = RagTraceContext.current();
        if (collector != null) {
            collector.recordFinalChunks(contents);
        }
    }

    private void recordRerankScores(List<Content> contents) {
        RagTraceCollector collector = RagTraceContext.current();
        if (collector != null) {
            collector.recordRerankScores(contents);
        }
    }
}
