package com.smartticket.ai.aggregator;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.ContentMetadata;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResilientContentAggregatorTest {

    @AfterEach
    void clearTrace() {
        RagTraceContext.clear();
    }

    @Test
    void recordsScoreReturnedByRerankingAggregator() {
        Content fallback = content("5", "1");
        Content reranked = Content.from(
                fallback.textSegment(),
                Map.of(ContentMetadata.RERANKED_SCORE, 0.91)
        );
        ContentAggregator fallbackAggregator = ignored -> List.of(fallback);
        ContentAggregator rerankingAggregator = ignored -> List.of(reranked);
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setFinalMaxResults(5);
        ResilientContentAggregator aggregator = new ResilientContentAggregator(
                fallbackAggregator, rerankingAggregator, properties);
        RagTraceCollector collector = RagTraceContext.start();

        aggregator.aggregate(Map.<Query, Collection<List<Content>>>of());

        assertEquals("{\"5:1\":0.91}", collector.rerankScoresJson());
        assertEquals("[\"5:1\"]", collector.finalChunkIdsJson());
    }

    private Content content(String documentId, String chunkIndex) {
        return Content.from(TextSegment.from("body", Metadata.from(Map.of(
                "source_doc_id", documentId,
                "chunk_index", chunkIndex
        ))));
    }
}
