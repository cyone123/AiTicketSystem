package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class MockEmbeddingModelTest {

    @Test
    void producesStableNormalizedVectorsWithConfiguredDimension() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        properties.setEmbeddingDimension(16);
        properties.setEmbeddingDelayMs(0);
        MockEmbeddingModel model = new MockEmbeddingModel(properties);

        List<Embedding> first = model.embedAll(List.of(
                TextSegment.from("same"),
                TextSegment.from("different")
        )).content();
        List<Embedding> second = model.embedAll(List.of(TextSegment.from("same"))).content();

        assertEquals(16, first.get(0).dimension());
        assertArrayEquals(first.get(0).vector(), second.get(0).vector());
        assertFalse(java.util.Arrays.equals(first.get(0).vector(), first.get(1).vector()));
    }
}
