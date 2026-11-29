package com.smartticket.ai.parsing;

import com.smartticket.ai.preprocessor.DocumentPreprocessingService;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.ai.preprocessor.IngestionRunContext;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.properties.DocumentIngestionProperties;
import com.smartticket.properties.FileProperties;
import dev.langchain4j.data.document.Document;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MineruIngestionIntegrationTest {
    @TempDir Path temp;

    @Test
    void enabledPdfRoutesParsedBlocksIntoExistingPipelineWithoutTextCleaner() {
        var parser = mock(MineruDocumentParsingService.class);
        var preprocessing = mock(DocumentPreprocessingService.class);
        when(parser.supports(".pdf")).thenReturn(true);
        var parsed = new ParsedDocument("4.1", List.of(StructuralDocumentChunkerTest.block("a", "text", "short", null, 1)));
        when(parser.parse(any(), any(), any(), any())).thenReturn(parsed);
        var source = source("doc.pdf"); var job = DocumentIngestJob.builder().id(1L).ingestVersion("version").build();
        var ingestor = ingestor(parser, preprocessing);
        ingestor.ingest(source, job, IngestionProgressReporter.noop());
        verify(preprocessing).ingestParsedDocument(eq(parsed), eq(source), any(IngestionRunContext.class));
        verify(preprocessing, never()).ingestWithPreprocessing(any(), any(), any());
    }

    @Test
    void enabledParserFailureDoesNotFallBackToPdfBox() {
        var parser = mock(MineruDocumentParsingService.class); var preprocessing = mock(DocumentPreprocessingService.class);
        when(parser.supports(".pdf")).thenReturn(true);
        when(parser.parse(any(), any(), any(), any())).thenThrow(new IllegalStateException("MinerU failed"));
        assertThrows(RuntimeException.class, () -> ingestor(parser, preprocessing).ingest(source("doc.pdf"),
                DocumentIngestJob.builder().id(1L).build(), IngestionProgressReporter.noop()));
        verifyNoInteractions(preprocessing);
    }

    @Test
    void disabledPdfStillUsesPdfBoxAndOtherFormatsKeepLegacyPath() throws Exception {
        try (var pdf = new PDDocument()) {
            var page = new PDPage(); pdf.addPage(page);
            try (var stream = new PDPageContentStream(pdf, page)) {
                stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 12);
                stream.newLineAtOffset(50, 700); stream.showText("Existing PDFBox path"); stream.endText();
            }
            pdf.save(temp.resolve("doc.pdf").toFile());
        }
        Files.writeString(temp.resolve("doc.txt"), "Existing text path");
        var parser = mock(MineruDocumentParsingService.class); var preprocessing = mock(DocumentPreprocessingService.class);
        var ingestor = ingestor(parser, preprocessing);
        var job = DocumentIngestJob.builder().id(1L).build();
        ingestor.ingest(source("doc.pdf"), job, IngestionProgressReporter.noop());
        ingestor.ingest(source("doc.txt"), job, IngestionProgressReporter.noop());
        verify(parser, never()).parse(any(), any(), any(), any());
        verify(preprocessing, times(2)).ingestWithPreprocessing(any(Document.class), any(), any());
    }

    @Test
    void emptyParsedDocumentCannotReachIndexing() {
        var preprocessing = new DocumentPreprocessingService();
        assertThrows(IllegalStateException.class, () -> preprocessing.ingestParsedDocument(
                new ParsedDocument("v", List.of()), source("doc.pdf"), IngestionRunContext.legacy()));
    }

    @Test
    void parsedShortChunksReceiveFinalIndexesAndUseBoundedEmbeddingPipeline() {
        var preprocessing = new DocumentPreprocessingService();
        var embedding = mock(dev.langchain4j.model.embedding.EmbeddingModel.class);
        var vectors = mock(dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore.class);
        var es = mock(com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService.class);
        ReflectionTestUtils.setField(preprocessing, "embeddingModel", embedding);
        ReflectionTestUtils.setField(preprocessing, "embeddingStore", vectors);
        ReflectionTestUtils.setField(preprocessing, "elasticsearchChunkIndexService", es);
        ReflectionTestUtils.setField(preprocessing, "embeddingExecutor", (java.util.concurrent.Executor) Runnable::run);
        when(embedding.embedAll(anyList())).thenAnswer(call -> {
            List<?> segments = call.getArgument(0);
            return dev.langchain4j.model.output.Response.from(segments.stream()
                    .map(ignored -> dev.langchain4j.data.embedding.Embedding.from(new float[]{1})).toList());
        });
        var context = IngestionRunContext.legacy(); context.setIngestVersion("new-version"); context.setJobId(12L);
        var parsed = new ParsedDocument("4.1", List.of(StructuralDocumentChunkerTest.block("p1-b0", "text", "short", null, 1),
                StructuralDocumentChunkerTest.block("p2-b0", "formula", "x+y", null, 2)));
        var source = source("doc.pdf");
        preprocessing.ingestParsedDocument(parsed, source, context);
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<dev.langchain4j.data.segment.TextSegment>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(es).indexSegments(eq(source), captor.capture(), anyInt());
        var chunks = captor.getValue();
        assertEquals(2, chunks.size());
        assertEquals("0", chunks.getFirst().metadata().getString("chunk_index"));
        assertEquals("1", chunks.getLast().metadata().getString("chunk_index"));
        assertEquals("2", chunks.getFirst().metadata().getString("total_chunks"));
        assertEquals("new-version", chunks.getFirst().metadata().getString("ingest_version"));
        assertEquals("2", chunks.getLast().metadata().getString("page_start"));
        verify(vectors).addAll(anyList(), eq(chunks));
    }

    EmbeddingStoreIngestorUtils ingestor(MineruDocumentParsingService parser, DocumentPreprocessingService preprocessing) {
        var ingestor = new EmbeddingStoreIngestorUtils(); var files = new FileProperties(); files.setLocation(temp.toString());
        ReflectionTestUtils.setField(ingestor, "mineruParser", parser);
        ReflectionTestUtils.setField(ingestor, "preprocessingService", preprocessing);
        ReflectionTestUtils.setField(ingestor, "fileProperties", files);
        ReflectionTestUtils.setField(ingestor, "ingestionProperties", new DocumentIngestionProperties());
        return ingestor;
    }

    SourceDocument source(String file) {
        var source = new SourceDocument(); source.setId(1L); source.setTitle(file); source.setStorageName(file);
        return source;
    }
}
