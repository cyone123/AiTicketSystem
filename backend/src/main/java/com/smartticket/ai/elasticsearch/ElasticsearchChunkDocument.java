package com.smartticket.ai.elasticsearch;

import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import lombok.Builder;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Data
@Builder
public class ElasticsearchChunkDocument {

    private String id;
    private String text;
    private String sourceDocId;
    private String title;
    private String storageName;
    private String chunkIndex;
    private String totalChunks;
    private String fileType;
    private String createdAt;
    private Double score;

    public static ElasticsearchChunkDocument fromSegment(SourceDocument sourceDocument, TextSegment segment) {
        Metadata metadata = segment.metadata();
        String sourceDocId = metadataValue(metadata, "source_doc_id", Objects.toString(sourceDocument.getId(), ""));
        String chunkIndex = metadataValue(metadata, "chunk_index", "");
        return ElasticsearchChunkDocument.builder()
                .id(documentId(sourceDocId, chunkIndex))
                .text(segment.text())
                .sourceDocId(sourceDocId)
                .title(metadataValue(metadata, "title", Objects.toString(sourceDocument.getTitle(), "")))
                .storageName(metadataValue(metadata, "storage_name", Objects.toString(sourceDocument.getStorageName(), "")))
                .chunkIndex(chunkIndex)
                .totalChunks(metadataValue(metadata, "total_chunks", ""))
                .fileType(metadataValue(metadata, "file_type", ""))
                .createdAt(metadataValue(metadata, "created_at", ""))
                .build();
    }

    public static String documentId(String sourceDocId, String chunkIndex) {
        return sourceDocId + ":" + chunkIndex;
    }

    public Map<String, Object> toSource() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("text", text);
        source.put("source_doc_id", sourceDocId);
        source.put("title", title);
        source.put("storage_name", storageName);
        source.put("chunk_index", chunkIndex);
        source.put("total_chunks", totalChunks);
        source.put("file_type", fileType);
        source.put("created_at", createdAt);
        return source;
    }

    public Metadata toMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source_doc_id", nullToEmpty(sourceDocId));
        metadata.put("title", nullToEmpty(title));
        metadata.put("storage_name", nullToEmpty(storageName));
        metadata.put("chunk_index", nullToEmpty(chunkIndex));
        metadata.put("total_chunks", nullToEmpty(totalChunks));
        metadata.put("file_type", nullToEmpty(fileType));
        metadata.put("created_at", nullToEmpty(createdAt));
        return Metadata.from(metadata);
    }

    private static String metadataValue(Metadata metadata, String key, String fallback) {
        String value = metadata.getString(key);
        return value == null ? fallback : value;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
