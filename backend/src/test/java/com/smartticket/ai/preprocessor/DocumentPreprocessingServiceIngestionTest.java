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

        doReturn(segments).when(service).preprocess(document, sourceDocument);
        when(embeddingModel.embedAll(segments)).thenReturn(Response.from(embeddings));
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);

        service.ingestWithPreprocessing(document, sourceDocument);

        verify(embeddingStore).addAll(embeddings, segments);
        verify(chunkIndexService).indexSegments(sourceDocument, segments);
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

        doReturn(segments).when(service).preprocess(document, sourceDocument);
        when(embeddingModel.embedAll(segments)).thenReturn(Response.from(embeddings));
        doThrow(new IllegalStateException("es down")).when(chunkIndexService)
                .indexSegments(sourceDocument, segments);
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "embeddingStore", embeddingStore);
        ReflectionTestUtils.setField(service, "elasticsearchChunkIndexService", chunkIndexService);

        assertThrows(IllegalStateException.class,
                () -> service.ingestWithPreprocessing(document, sourceDocument));

        verify(embeddingStore).addAll(embeddings, segments);
        verify(chunkIndexService).indexSegments(sourceDocument, segments);
    }

    private SourceDocument sourceDocument() {
        return new SourceDocument(7, "handbook.pdf", "stored.pdf", LocalDateTime.now(), 0);
    }

    private TextSegment segment(String text) {
        return TextSegment.from(text, Metadata.from(Map.of(
                "source_doc_id", "7",
                "chunk_index", "0"
        )));
    }
}
