package com.smartticket.ai.aggregator;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RrfContentAggregatorTest {

    @Test
    void aggregateDeduplicatesChunksAndUsesRankSignals() {
        Content a = content("1", "0", "A");
        Content b = content("1", "1", "B");
        Content c = content("1", "2", "C");

        RrfContentAggregator aggregator = new RrfContentAggregator(60, 3);

        List<Content> result = aggregator.aggregate(Map.of(
                Query.from("question"),
                List.of(
                        List.of(a, b),
                        List.of(c, a)
                )
        ));

        assertEquals(3, result.size());
        assertEquals("A", result.get(0).textSegment().text());
        assertEquals("C", result.get(1).textSegment().text());
        assertEquals("B", result.get(2).textSegment().text());
    }

    @Test
    void aggregateLimitsFusionCandidatePool() {
        RrfContentAggregator aggregator = new RrfContentAggregator(60, 1);

        List<Content> result = aggregator.aggregate(Map.of(
                Query.from("question"),
                List.of(List.of(
                        content("1", "0", "A"),
                        content("1", "1", "B")
                ))
        ));

        assertEquals(1, result.size());
    }

    private Content content(String sourceDocId, String chunkIndex, String text) {
        Metadata metadata = Metadata.from(Map.of(
                "source_doc_id", sourceDocId,
                "chunk_index", chunkIndex
        ));
        return Content.from(TextSegment.from(text, metadata));
    }
}
