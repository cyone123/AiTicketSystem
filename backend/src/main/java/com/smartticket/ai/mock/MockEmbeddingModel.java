package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 维度固定、同文本始终得到同向量的本地 EmbeddingModel。
 */
public class MockEmbeddingModel implements EmbeddingModel {

    private final BenchmarkMockProperties properties;

    public MockEmbeddingModel(BenchmarkMockProperties properties) {
        this.properties = properties;
    }

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
        sleep(properties.getEmbeddingDelayMs());
        List<Embedding> embeddings = segments.stream()
                .map(segment -> Embedding.from(vectorFor(segment.text())))
                .toList();
        return Response.from(embeddings);
    }

    @Override
    public int dimension() {
        return Math.max(1, properties.getEmbeddingDimension());
    }

    private float[] vectorFor(String text) {
        int dimension = dimension();
        float[] vector = new float[dimension];
        long state = properties.getSeed() ^ hash64(text == null ? "" : text);
        double normSquared = 0.0;
        for (int i = 0; i < dimension; i++) {
            state = xorshift64(state + i + 1);
            float value = ((state >>> 40) / (float) (1L << 24)) * 2.0f - 1.0f;
            vector[i] = value;
            normSquared += value * value;
        }
        float norm = (float) Math.sqrt(normSquared);
        if (norm > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] /= norm;
            }
        }
        return vector;
    }

    private long hash64(String text) {
        long hash = 0xcbf29ce484222325L;
        for (byte value : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= value & 0xffL;
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    private long xorshift64(long value) {
        value ^= value << 13;
        value ^= value >>> 7;
        value ^= value << 17;
        return value;
    }

    private void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            TimeUnit.MILLISECONDS.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("mock embedding interrupted", e);
        }
    }
}
