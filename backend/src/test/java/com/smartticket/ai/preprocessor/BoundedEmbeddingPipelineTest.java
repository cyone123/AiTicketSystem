package com.smartticket.ai.preprocessor;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class BoundedEmbeddingPipelineTest {

    @Test
    void runsEmbeddingConcurrentlyButHonorsPerDocumentWindow() throws Exception {
        ExecutorService embeddingExecutor = Executors.newFixedThreadPool(4);
        CountDownLatch firstWindowStarted = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        doAnswer(invocation -> {
            List<TextSegment> batch = invocation.getArgument(0);
            calls.incrementAndGet();
            int current = active.incrementAndGet();
            maxActive.accumulateAndGet(current, Math::max);
            firstWindowStarted.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test release timed out");
                }
                return Response.from(List.of(Embedding.from(new float[]{1.0f})));
            } finally {
                active.decrementAndGet();
            }
        }).when(embeddingModel).embedAll(any());

        PipelineFixture fixture = fixture(embeddingModel, embeddingExecutor, 4);
        IngestionRunContext context = context(1, 4, 2, 2);
        CompletableFuture<Void> ingestion = CompletableFuture.runAsync(
                () -> fixture.service.ingestWithPreprocessing(Document.from("ignored"), fixture.document, context)
        );

        try {
            assertTrue(firstWindowStarted.await(5, TimeUnit.SECONDS));
            assertEquals(2, calls.get());
            assertEquals(2, maxActive.get());
        } finally {
            release.countDown();
        }
        ingestion.get(5, TimeUnit.SECONDS);

        assertEquals(4, calls.get());
        assertEquals(2, maxActive.get());
        assertEquals(4, context.getMetrics().getEmbeddingBatchCount());
        embeddingExecutor.shutdownNow();
    }

    @Test
    void cancelsOutstandingEmbeddingWhenOneBatchFails() throws Exception {
        ExecutorService embeddingExecutor = Executors.newFixedThreadPool(2);
        CountDownLatch secondStarted = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        doAnswer(invocation -> {
            List<TextSegment> batch = invocation.getArgument(0);
            if (batch.get(0).text().equals("chunk-1")) {
                assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
                throw new IllegalStateException("embedding boom");
            }
            secondStarted.countDown();
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(10));
                return Response.from(List.of(Embedding.from(new float[]{2.0f})));
            } catch (InterruptedException e) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
                throw new IllegalStateException("cancelled", e);
            }
        }).when(embeddingModel).embedAll(any());

        PipelineFixture fixture = fixture(embeddingModel, embeddingExecutor, 3);
        IngestionRunContext context = context(1, 2, 2, 2);

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> fixture.service.ingestWithPreprocessing(Document.from("ignored"), fixture.document, context)
        );

        assertEquals("embedding boom", error.getMessage());
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
        verify(fixture.embeddingStore, never()).addAll(any(), any());
        embeddingExecutor.shutdownNow();
    }

    private PipelineFixture fixture(EmbeddingModel embeddingModel,
                                    ExecutorService embeddingExecutor,
                                    int segmentCount) {
        DocumentPreprocessingService service = spy(new DocumentPreprocessingService());
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);
        SourceDocument document = new SourceDocument(
                7L, "handbook.pdf", "stored.pdf", LocalDateTime.now(), 0
        );
        List<TextSegment> segments = new ArrayList<>();
        for (int i = 1; i <= segmentCount; i++) {
            segments.add(TextSegment.from("chunk-" + i));
        }
        doReturn(segments).when(service).preprocess(any(), any(), any());
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);
        ReflectionTestUtils.setField(service, "embeddingExecutor", embeddingExecutor);
        return new PipelineFixture(service, embeddingStore, document);
    }

    private IngestionRunContext context(int embeddingBatchSize,
                                        int embeddingConcurrency,
                                        int maxInFlight,
                                        int vectorBatchSize) {
        return IngestionRunContext.builder()
                .embeddingBatchSize(embeddingBatchSize)
                .embeddingConcurrency(embeddingConcurrency)
                .embeddingMaxInFlightPerDocument(maxInFlight)
                .vectorWriteBatchSize(vectorBatchSize)
                .elasticsearchBulkBatchSize(100)
                .maxChunkCount(100)
                .progressReporter(IngestionProgressReporter.noop())
                .build();
    }

    private record PipelineFixture(DocumentPreprocessingService service,
                                   PgVectorEmbeddingStore embeddingStore,
                                   SourceDocument document) {
    }
}
