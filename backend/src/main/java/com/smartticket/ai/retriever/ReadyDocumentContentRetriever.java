package com.smartticket.ai.retriever;

import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

import java.util.List;

public class ReadyDocumentContentRetriever implements ContentRetriever {

    private final ContentRetriever delegate;
    private final SourceDocumentMapper sourceDocumentMapper;

    public ReadyDocumentContentRetriever(ContentRetriever delegate, SourceDocumentMapper sourceDocumentMapper) {
        this.delegate = delegate;
        this.sourceDocumentMapper = sourceDocumentMapper;
    }

    @Override
    public List<Content> retrieve(Query query) {
        return delegate.retrieve(query).stream()
                .filter(this::isCurrentReadyVersion)
                .toList();
    }

    private boolean isCurrentReadyVersion(Content content) {
        String sourceDocId = content.textSegment().metadata().getString("source_doc_id");
        if (sourceDocId == null || sourceDocId.isBlank()) {
            return true;
        }
        SourceDocument document = sourceDocumentMapper.selectById(Integer.valueOf(sourceDocId));
        if (document == null) {
            return false;
        }
        String contentVersion = content.textSegment().metadata().getString("ingest_version");
        String readyVersion = document.getReadyIngestVersion();
        if (readyVersion == null || readyVersion.isBlank()) {
            return contentVersion == null || contentVersion.isBlank();
        }
        return readyVersion.equals(contentVersion);
    }
}
