package com.smartticket.ai.trace;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.ContentMetadata;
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

        assertEquals("[]", collector.finalChunkIdsJson());
        collector.recordFinalChunks(List.of(content));

        assertEquals("[\"12:3\"]", collector.finalChunkIdsJson());
        assertTrue(collector.vectorHitsJson().contains("12:3"));
        assertTrue(!collector.vectorHitsJson().contains("secret body"));
        assertEquals("secret body", collector.getRetrievedContexts().get(0).getText());
        assertEquals("secret body", collector.getFinalContexts().get(0).getText());
    }

    @Test
    void retrievedChunkIdsFollowFusedRankingInsteadOfRawRetrieverHits() {
        RagTraceCollector collector = new RagTraceCollector();
        Content vectorOnly = content("1", "0", "vector only");
        Content fusedFirst = content("2", "0", "fused first");
        Content fusedSecond = content("3", "0", "fused second");

        collector.recordRetrieverHits("Vector", "query", List.of(vectorOnly, fusedSecond));
        collector.recordRetrieverHits("BM25", "query", List.of(fusedFirst));
        collector.recordFusedHits(List.of(fusedFirst, fusedSecond));

        assertEquals("[\"2:0\",\"3:0\"]", collector.retrievedChunkIdsJson());
    }

    @Test
    void recordsRerankScoreByStableChunkIdentifier() {
        RagTraceCollector collector = new RagTraceCollector();
        Content content = Content.from(
                TextSegment.from("body", Metadata.from(Map.of(
                        "source_doc_id", "21",
                        "chunk_index", "4"
                ))),
                Map.of(ContentMetadata.RERANKED_SCORE, 0.875)
        );

        collector.recordRerankScores(List.of(content));

        assertEquals("{\"21:4\":0.875}", collector.rerankScoresJson());
    }

    private Content content(String sourceDocumentId, String chunkIndex, String text) {
        return Content.from(TextSegment.from(text, Metadata.from(Map.of(
                "source_doc_id", sourceDocumentId,
                "chunk_index", chunkIndex
        ))));
    }
}
