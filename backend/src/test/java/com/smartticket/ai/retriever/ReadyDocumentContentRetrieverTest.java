package com.smartticket.ai.retriever;

import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyCollection;

class ReadyDocumentContentRetrieverTest {

    @Test
    void filtersOutStagedVersionBeforeItIsReady() {
        Content legacy = content("legacy", Map.of("source_doc_id", "7", "chunk_index", "0"));
        Content staged = content("staged", Map.of("source_doc_id", "7", "chunk_index", "1", "ingest_version", "v2"));
        ContentRetriever delegate = query -> List.of(legacy, staged);
        SourceDocumentMapper mapper = mock(SourceDocumentMapper.class);
        SourceDocument document = sourceDocument();
        document.setReadyIngestVersion(null);
        when(mapper.selectBatchIds(anyCollection())).thenReturn(List.of(document));
        ReadyDocumentContentRetriever retriever = new ReadyDocumentContentRetriever(delegate, mapper);

        List<Content> contents = retriever.retrieve(Query.from("question"));

        assertEquals(1, contents.size());
        assertEquals("legacy", contents.get(0).textSegment().text());
        verify(mapper).selectBatchIds(anyCollection());
    }

    @Test
    void returnsOnlyCurrentReadyVersionAfterPublish() {
        Content oldVersion = content("old", Map.of("source_doc_id", "7", "chunk_index", "0", "ingest_version", "v1"));
        Content readyVersion = content("ready", Map.of("source_doc_id", "7", "chunk_index", "1", "ingest_version", "v2"));
        ContentRetriever delegate = query -> List.of(oldVersion, readyVersion);
        SourceDocumentMapper mapper = mock(SourceDocumentMapper.class);
        SourceDocument document = sourceDocument();
        document.setReadyIngestVersion("v2");
        when(mapper.selectBatchIds(anyCollection())).thenReturn(List.of(document));
        ReadyDocumentContentRetriever retriever = new ReadyDocumentContentRetriever(delegate, mapper);

        List<Content> contents = retriever.retrieve(Query.from("question"));

        assertEquals(1, contents.size());
        assertEquals("ready", contents.get(0).textSegment().text());
        verify(mapper).selectBatchIds(anyCollection());
    }

    @Test
    void rejectsCandidateOutsideSelectedKnowledgeBase() {
        Content candidate = content("other", Map.of(
                "source_doc_id", "7",
                "chunk_index", "0",
                "ingest_version", "v2"
        ));
        SourceDocumentMapper mapper = mock(SourceDocumentMapper.class);
        SourceDocument document = sourceDocument();
        document.setKnowledgeBaseId(99L);
        document.setReadyIngestVersion("v2");
        when(mapper.selectBatchIds(anyCollection())).thenReturn(List.of(document));
        ReadyDocumentContentRetriever retriever = new ReadyDocumentContentRetriever(
                query -> List.of(candidate),
                mapper,
                java.util.Set.of(12L)
        );

        assertEquals(List.of(), retriever.retrieve(Query.from("question")));
    }

    private Content content(String text, Map<String, Object> metadata) {
        return Content.from(TextSegment.from(text, Metadata.from(metadata)));
    }

    private SourceDocument sourceDocument() {
        return new SourceDocument(7L, "handbook.pdf", "stored.pdf", LocalDateTime.now(), 2);
    }
}
