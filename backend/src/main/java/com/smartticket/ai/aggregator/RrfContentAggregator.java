package com.smartticket.ai.aggregator;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.query.Query;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class RrfContentAggregator implements ContentAggregator {

    private final int rrfK;
    private final int candidatePoolSize;

    public RrfContentAggregator(int rrfK, int candidatePoolSize) {
        this.rrfK = rrfK;
        this.candidatePoolSize = candidatePoolSize;
    }

    @Override
    public List<Content> aggregate(Map<Query, Collection<List<Content>>> queryToContents) {
        Map<String, RankedContent> rankedByChunk = new LinkedHashMap<>();

        for (Collection<List<Content>> retrieverResults : queryToContents.values()) {
            for (List<Content> resultList : retrieverResults) {
                for (int i = 0; i < resultList.size(); i++) {
                    Content content = resultList.get(i);
                    String chunkKey = chunkKey(content);
                    double score = 1.0 / (rrfK + i + 1.0);
                    rankedByChunk.compute(chunkKey, (key, existing) -> {
                        if (existing == null) {
                            return new RankedContent(content, score);
                        }
                        existing.addScore(score);
                        return existing;
                    });
                }
            }
        }

        List<Content> fused = rankedByChunk.values().stream()
                .sorted(Comparator.comparingDouble(RankedContent::score).reversed())
                .limit(candidatePoolSize)
                .map(RankedContent::content)
                .toList();

        RagTraceCollector collector = RagTraceContext.current();
        if (collector != null) {
            collector.recordFusedHits(fused);
        }
        log.info("RRF fused {} unique candidates into a {}-item candidate pool",
                rankedByChunk.size(), fused.size());
        log.debug("RRF selected chunk ids: {}", selectedChunkIds(fused));
        return fused;
    }

    private String chunkKey(Content content) {
        String sourceDocId = content.textSegment().metadata().getString("source_doc_id");
        String chunkIndex = content.textSegment().metadata().getString("chunk_index");
        if (sourceDocId != null && chunkIndex != null) {
            return sourceDocId + ":" + chunkIndex;
        }
        return content.textSegment().text();
    }

    private List<String> selectedChunkIds(List<Content> contents) {
        List<String> ids = new ArrayList<>();
        for (Content content : contents) {
            ids.add(chunkKey(content));
        }
        return ids;
    }

    private record RankedContent(Content content, double score) {

        private RankedContent addScore(double extraScore) {
            return new RankedContent(content, score + extraScore);
        }
    }
}
