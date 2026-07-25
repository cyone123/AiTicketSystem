package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;

import java.util.ArrayList;
import java.util.List;

final class VectorBatchAccumulator {

    private final int batchSize;
    private final BatchWriter writer;
    private final List<Embedding> embeddings;
    private final List<TextSegment> segments;

    VectorBatchAccumulator(int batchSize, BatchWriter writer) {
        this.batchSize = Math.max(1, batchSize);
        this.writer = writer;
        this.embeddings = new ArrayList<>(this.batchSize);
        this.segments = new ArrayList<>(this.batchSize);
    }

    void addAll(List<Embedding> batchEmbeddings, List<TextSegment> batchSegments) {
        if (batchEmbeddings.size() != batchSegments.size()) {
            throw new IllegalArgumentException("Embedding and segment batch sizes differ");
        }
        for (int i = 0; i < batchSegments.size(); i++) {
            embeddings.add(batchEmbeddings.get(i));
            segments.add(batchSegments.get(i));
            if (embeddings.size() == batchSize) {
                flush();
            }
        }
    }

    void flush() {
        if (embeddings.isEmpty()) {
            return;
        }
        writer.write(List.copyOf(embeddings), List.copyOf(segments));
        embeddings.clear();
        segments.clear();
    }

    int bufferedSize() {
        return embeddings.size();
    }

    @FunctionalInterface
    interface BatchWriter {
        void write(List<Embedding> embeddings, List<TextSegment> segments);
    }
}
