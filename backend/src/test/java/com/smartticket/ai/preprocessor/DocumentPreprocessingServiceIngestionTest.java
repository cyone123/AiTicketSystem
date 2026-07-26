package com.smartticket.ai.preprocessor;

import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentPreprocessingServiceIngestionTest {

    @Test
    void ingestWithPreprocessingWritesPgVectorAndElasticsearch() {
        DocumentPreprocessingService service = spy(new DocumentPreprocessingService());
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);
        SourceDocument sourceDocument = sourceDocument();
        Document document = Document.from("ignored");
        List<TextSegment> segments = List.of(segment("chunk"));
        List<Embedding> embeddings = List.of(Embedding.from(new float[]{0.1f}));

        doReturn(segments).when(service).preprocess(any(Document.class), any(SourceDocument.class), any(IngestionRunContext.class));
        when(embeddingModel.embedAll(segments)).thenReturn(Response.from(embeddings));
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);
        ReflectionTestUtils.setField(service, "embeddingExecutor", (java.util.concurrent.Executor) Runnable::run);

        service.ingestWithPreprocessing(document, sourceDocument);

        verify(embeddingStore).addAll(embeddings, segments);
        verify(chunkIndexService).indexSegments(sourceDocument, segments, 100);
    }

    @Test
    void ingestWithPreprocessingPropagatesElasticsearchIndexingFailure() {
        DocumentPreprocessingService service = spy(new DocumentPreprocessingService());
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);
        SourceDocument sourceDocument = sourceDocument();
        Document document = Document.from("ignored");
        List<TextSegment> segments = List.of(segment("chunk"));
        List<Embedding> embeddings = List.of(Embedding.from(new float[]{0.1f}));

        doReturn(segments).when(service).preprocess(any(Document.class), any(SourceDocument.class), any(IngestionRunContext.class));
        when(embeddingModel.embedAll(segments)).thenReturn(Response.from(embeddings));
        doThrow(new IllegalStateException("es down")).when(chunkIndexService)
                .indexSegments(sourceDocument, segments, 100);
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);
        ReflectionTestUtils.setField(service, "embeddingExecutor", (java.util.concurrent.Executor) Runnable::run);

        assertThrows(IllegalStateException.class,
                () -> service.ingestWithPreprocessing(document, sourceDocument));

        verify(embeddingStore).addAll(embeddings, segments);
        verify(chunkIndexService).indexSegments(sourceDocument, segments, 100);
    }

    @Test
    void ingestWithPreprocessingSplitsEmbeddingAndVectorBatches() {
        DocumentPreprocessingService service = spy(new DocumentPreprocessingService());
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        PgVectorEmbeddingStore embeddingStore = mock(PgVectorEmbeddingStore.class);
        ElasticsearchChunkIndexService chunkIndexService = mock(ElasticsearchChunkIndexService.class);
        SourceDocument sourceDocument = sourceDocument();
        Document document = Document.from("ignored");
        List<TextSegment> segments = List.of(segment("chunk1"), segment("chunk2"), segment("chunk3"));
        List<Embedding> firstEmbeddings = List.of(
                Embedding.from(new float[]{0.1f}),
                Embedding.from(new float[]{0.2f})
        );
        List<Embedding> secondEmbeddings = List.of(Embedding.from(new float[]{0.3f}));
        IngestionRunContext context = IngestionRunContext.builder()
                .embeddingBatchSize(2)
                .embeddingConcurrency(2)
                .embeddingMaxInFlightPerDocument(2)
                .vectorWriteBatchSize(3)
                .elasticsearchBulkBatchSize(2)
                .maxChunkCount(10)
                .progressReporter(IngestionProgressReporter.noop())
                .build();

        doReturn(segments).when(service).preprocess(document, sourceDocument, context);
        when(embeddingModel.embedAll(segments.subList(0, 2))).thenReturn(Response.from(firstEmbeddings));
        when(embeddingModel.embedAll(segments.subList(2, 3))).thenReturn(Response.from(secondEmbeddings));
        when(chunkIndexService.isEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);
        ReflectionTestUtils.setField(service, "embeddingExecutor", (java.util.concurrent.Executor) Runnable::run);

        service.ingestWithPreprocessing(document, sourceDocument, context);

        verify(embeddingModel).embedAll(segments.subList(0, 2));
        verify(embeddingModel).embedAll(segments.subList(2, 3));
        verify(embeddingStore).addAll(
                List.of(firstEmbeddings.get(0), firstEmbeddings.get(1), secondEmbeddings.get(0)),
                segments
        );
        verify(chunkIndexService).indexSegments(sourceDocument, segments, 2);
        assertEquals(3, context.getMetrics().getChunkCount());
        assertEquals(2, context.getMetrics().getEmbeddingBatchCount());
        assertEquals(1, context.getMetrics().getPgVectorWriteBatchCount());
        assertEquals(2, context.getMetrics().getElasticsearchWriteBatchCount());
        assertTrue(context.getMetrics().getEmbeddingDurationMs() >= 0);
        assertTrue(context.getMetrics().getPgVectorWriteDurationMs() >= 0);
        assertTrue(context.getMetrics().getElasticsearchWriteDurationMs() >= 0);
    }

    private SourceDocument sourceDocument() {
        return new SourceDocument(7L, "handbook.pdf", "stored.pdf", LocalDateTime.now(), 0);
    }

    private TextSegment segment(String text) {
        return TextSegment.from(text, Metadata.from(Map.of(
                "source_doc_id", "7",
                "chunk_index", "0"
        )));
    }
}
