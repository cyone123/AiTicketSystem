package com.smartticket.ai.trace;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagTraceCollectorTest {

    @Test
    void recordsRetrieverAndFusedChunkIdentifiersWithoutText() {
        RagTraceCollector collector = new RagTraceCollector();
        Content content = Content.from(TextSegment.from("secret body", Metadata.from(Map.of(
                "source_doc_id", "12",
                "chunk_index", "3"
        ))));

        collector.recordRetrieverHits("Vector", "query", List.of(content));
        collector.recordFusedHits(List.of(content));

        assertEquals("[\"12:3\"]", collector.finalChunkIdsJson());
        assertTrue(collector.vectorHitsJson().contains("12:3"));
        assertTrue(!collector.vectorHitsJson().contains("secret body"));
        assertEquals("secret body", collector.getRetrievedContexts().get(0).getText());
        assertEquals("secret body", collector.getFinalContexts().get(0).getText());
    }
}
