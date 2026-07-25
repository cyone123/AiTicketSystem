package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VectorBatchAccumulatorTest {

    @Test
    void flushesFullBatchesAndFinalPartialBatch() {
        List<Integer> writeSizes = new ArrayList<>();
        VectorBatchAccumulator accumulator = new VectorBatchAccumulator(
                3,
                (embeddings, segments) -> writeSizes.add(embeddings.size())
        );
        List<Embedding> embeddings = List.of(
                embedding(1), embedding(2), embedding(3), embedding(4), embedding(5)
        );
        List<TextSegment> segments = List.of(
                segment("1"), segment("2"), segment("3"), segment("4"), segment("5")
        );

        accumulator.addAll(embeddings.subList(0, 2), segments.subList(0, 2));
        accumulator.addAll(embeddings.subList(2, 5), segments.subList(2, 5));

        assertEquals(List.of(3), writeSizes);
        assertEquals(2, accumulator.bufferedSize());

        accumulator.flush();

        assertEquals(List.of(3, 2), writeSizes);
        assertEquals(0, accumulator.bufferedSize());
    }

    private Embedding embedding(float value) {
        return Embedding.from(new float[]{value});
    }

    private TextSegment segment(String value) {
        return TextSegment.from(value);
    }
}
