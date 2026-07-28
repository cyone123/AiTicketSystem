package com.smartticket.ai.aggregator;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.query.Query;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Slf4j
public class ResilientContentAggregator implements ContentAggregator {

    private final ContentAggregator fallbackAggregator;
    private final ContentAggregator rerankingAggregator;
    private final HybridRetrievalProperties properties;

    public ResilientContentAggregator(ContentAggregator fallbackAggregator,
                                      ContentAggregator rerankingAggregator,
                                      HybridRetrievalProperties properties) {
        this.fallbackAggregator = fallbackAggregator;
        this.rerankingAggregator = rerankingAggregator;
        this.properties = properties;
    }

    @Override
    public List<Content> aggregate(Map<Query, Collection<List<Content>>> queryToContents) {
        List<Content> fallback = fallbackAggregator.aggregate(queryToContents);
        if (rerankingAggregator == null || fallback.isEmpty()) {
            recordRerankScores(List.of());
            recordFinal(fallback);
            return fallback;
        }

        try {
            List<Content> reranked = rerankingAggregator.aggregate(queryToContents);
            List<Content> selected = reranked.stream()
                    .limit(properties.getFinalMaxResults())
                    .toList();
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
