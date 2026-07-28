package com.smartticket.ai.retriever;

import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public class ReadyDocumentContentRetriever implements ContentRetriever {

    private final ContentRetriever delegate;
    private final SourceDocumentMapper sourceDocumentMapper;
    private final Set<Long> knowledgeBaseIds;

    public ReadyDocumentContentRetriever(ContentRetriever delegate, SourceDocumentMapper sourceDocumentMapper) {
        this(delegate, sourceDocumentMapper, Set.of());
    }

    public ReadyDocumentContentRetriever(ContentRetriever delegate,
                                         SourceDocumentMapper sourceDocumentMapper,
                                         Set<Long> knowledgeBaseIds) {
        this.delegate = delegate;
        this.sourceDocumentMapper = sourceDocumentMapper;
        this.knowledgeBaseIds = Set.copyOf(knowledgeBaseIds);
    }

    @Override
    public List<Content> retrieve(Query query) {
        List<Content> candidates = delegate.retrieve(query);
        Set<Long> documentIds = candidates.stream()
                .map(this::sourceDocumentId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (documentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, SourceDocument> documents = sourceDocumentMapper.selectBatchIds(documentIds).stream()
                .collect(Collectors.toMap(SourceDocument::getId, Function.identity()));
        return candidates.stream()
                .filter(content -> isCurrentReadyVersion(content, documents))
                .toList();
    }

    private boolean isCurrentReadyVersion(Content content, Map<Long, SourceDocument> documents) {
        Long sourceDocId = sourceDocumentId(content);
        if (sourceDocId == null) {
            return false;
        }
        SourceDocument document = documents.get(sourceDocId);
        if (document == null) {
            return false;
        }
        if (!knowledgeBaseIds.isEmpty() && !knowledgeBaseIds.contains(document.getKnowledgeBaseId())) {
            return false;
        }
        String contentVersion = content.textSegment().metadata().getString("ingest_version");
        String readyVersion = document.getReadyIngestVersion();
        if (readyVersion == null || readyVersion.isBlank()) {
            return contentVersion == null || contentVersion.isBlank();
        }
        return readyVersion.equals(contentVersion);
    }

    private Long sourceDocumentId(Content content) {
        String value = content.textSegment().metadata().getString("source_doc_id");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
