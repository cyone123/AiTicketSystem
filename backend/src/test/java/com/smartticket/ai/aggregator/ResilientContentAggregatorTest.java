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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Test
    void rerankerReceivesOnlyRrfCandidatePoolAndFinalResultIsTruncated() {
        Query query = Query.from("question");
        Content rawOnly = content("1", "0");
        Content fusedFirst = content("2", "0");
        Content fusedSecond = content("3", "0");
        Content fusedThird = content("4", "0");
        List<Content> fusedCandidates = List.of(fusedFirst, fusedSecond, fusedThird);
        ContentAggregator fusionAggregator = ignored -> fusedCandidates;
        AtomicReference<Map<Query, Collection<List<Content>>>> received = new AtomicReference<>();
        ContentAggregator rerankingAggregator = input -> {
            received.set(input);
            return List.of(fusedThird, fusedSecond, fusedFirst);
        };
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setFinalMaxResults(2);
        ResilientContentAggregator aggregator = new ResilientContentAggregator(
                fusionAggregator, rerankingAggregator, properties);

        List<Content> result = aggregator.aggregate(Map.of(
                query,
                List.of(List.of(rawOnly, fusedFirst), List.of(fusedSecond, fusedThird))
        ));

        assertEquals(fusedCandidates, received.get().get(query).iterator().next());
        assertEquals(List.of(fusedThird, fusedSecond), result);
    }

    @Test
    void rrfOnlyUsesCandidatePoolForRetrievedTraceAndFinalLimitForContext() {
        Query query = Query.from("question");
        Content first = content("1", "0");
        Content second = content("2", "0");
        Content third = content("3", "0");
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setFusionCandidateMaxResults(3);
        properties.setFinalMaxResults(2);
        ResilientContentAggregator aggregator = new ResilientContentAggregator(
                new RrfContentAggregator(60, 3), null, properties);
        RagTraceCollector collector = RagTraceContext.start();

        List<Content> result = aggregator.aggregate(Map.of(
                query,
                List.of(List.of(first, second, third))
        ));

        assertEquals(List.of(first, second), result);
        assertEquals("[\"1:0\",\"2:0\",\"3:0\"]", collector.retrievedChunkIdsJson());
        assertEquals("[\"1:0\",\"2:0\"]", collector.finalChunkIdsJson());
        assertEquals(3, collector.getRetrievedContexts().size());
        assertEquals(2, collector.getFinalContexts().size());
        assertEquals("RRF", collector.getRetrievedContexts().get(0).getRetriever());
    }

    @Test
    void rerankerFailureDegradesToFirstFinalRrfCandidates() {
        Query query = Query.from("question");
        Content first = content("1", "0");
        Content second = content("2", "0");
        Content third = content("3", "0");
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setFusionCandidateMaxResults(3);
        properties.setFinalMaxResults(2);
        properties.setRerankerFailureMode(HybridRetrievalProperties.FailureMode.DEGRADE);
        ResilientContentAggregator aggregator = new ResilientContentAggregator(
                new RrfContentAggregator(60, 3),
                ignored -> { throw new IllegalStateException("reranker unavailable"); },
                properties
        );
        RagTraceCollector collector = RagTraceContext.start();

        List<Content> result = aggregator.aggregate(Map.of(
                query,
                List.of(List.of(first, second, third))
        ));

        assertEquals(List.of(first, second), result);
        assertEquals("[\"1:0\",\"2:0\",\"3:0\"]", collector.retrievedChunkIdsJson());
        assertEquals("[\"1:0\",\"2:0\"]", collector.finalChunkIdsJson());
        assertEquals("{}", collector.rerankScoresJson());
    }

    @Test
    void rejectsFusionCandidatePoolSmallerThanFinalResultLimit() {
        HybridRetrievalProperties properties = new HybridRetrievalProperties();
        properties.setFusionCandidateMaxResults(4);
        properties.setFinalMaxResults(5);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                properties::validateCandidatePool
        );

        assertEquals(
                "rag.hybrid.fusion-candidate-max-results must be greater than or equal to "
                        + "rag.hybrid.final-max-results",
                exception.getMessage()
        );
    }

    private Content content(String documentId, String chunkIndex) {
        return Content.from(TextSegment.from("body", Metadata.from(Map.of(
                "source_doc_id", documentId,
                "chunk_index", chunkIndex
        ))));
    }
}
