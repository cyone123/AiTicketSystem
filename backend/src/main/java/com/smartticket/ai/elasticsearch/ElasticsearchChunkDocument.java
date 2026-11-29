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
    private String knowledgeBaseId;
    private String title;
    private String storageName;
    private String chunkIndex;
    private String totalChunks;
    private String fileType;
    private String createdAt;
    private String ingestVersion;
    private String ingestJobId;
    private String headingPath;
    private String pageStart;
    private String pageEnd;
    private String sourceBlockIds;
    private String contentType;
    private String parserVersion;
    private String assetRefs;
    private Double score;

    public static ElasticsearchChunkDocument fromSegment(SourceDocument sourceDocument, TextSegment segment) {
        Metadata metadata = segment.metadata();
        String sourceDocId = metadataValue(metadata, "source_doc_id", Objects.toString(sourceDocument.getId(), ""));
        String chunkIndex = metadataValue(metadata, "chunk_index", "");
        String ingestVersion = metadataValue(metadata, "ingest_version", "");
        return ElasticsearchChunkDocument.builder()
                .id(documentId(sourceDocId, ingestVersion, chunkIndex))
                .text(segment.text())
                .sourceDocId(sourceDocId)
                .knowledgeBaseId(metadataValue(metadata, "knowledge_base_id",
                        Objects.toString(sourceDocument.getKnowledgeBaseId(), "")))
                .title(metadataValue(metadata, "title", Objects.toString(sourceDocument.getTitle(), "")))
                .storageName(metadataValue(metadata, "storage_name", Objects.toString(sourceDocument.getStorageName(), "")))
                .chunkIndex(chunkIndex)
                .totalChunks(metadataValue(metadata, "total_chunks", ""))
                .fileType(metadataValue(metadata, "file_type", ""))
                .createdAt(metadataValue(metadata, "created_at", ""))
                .ingestVersion(ingestVersion)
                .ingestJobId(metadataValue(metadata, "ingest_job_id", ""))
                .headingPath(metadataValue(metadata, "heading_path", ""))
                .pageStart(metadataValue(metadata, "page_start", ""))
                .pageEnd(metadataValue(metadata, "page_end", ""))
                .sourceBlockIds(metadataValue(metadata, "source_block_ids", ""))
                .contentType(metadataValue(metadata, "content_type", ""))
                .parserVersion(metadataValue(metadata, "parser_version", ""))
                .assetRefs(metadataValue(metadata, "asset_refs", ""))
                .build();
    }

    public static String documentId(String sourceDocId, String chunkIndex) {
        return documentId(sourceDocId, "", chunkIndex);
    }

    public static String documentId(String sourceDocId, String ingestVersion, String chunkIndex) {
        if (ingestVersion == null || ingestVersion.isBlank()) {
            return sourceDocId + ":" + chunkIndex;
        }
        return sourceDocId + ":" + ingestVersion + ":" + chunkIndex;
    }

    public Map<String, Object> toSource() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("text", text);
        source.put("source_doc_id", sourceDocId);
        source.put("knowledge_base_id", knowledgeBaseId);
        source.put("title", title);
        source.put("storage_name", storageName);
        source.put("chunk_index", chunkIndex);
        source.put("total_chunks", totalChunks);
        source.put("file_type", fileType);
        source.put("created_at", createdAt);
        source.put("ingest_version", ingestVersion);
        source.put("ingest_job_id", ingestJobId);
        source.put("heading_path", headingPath);
        source.put("page_start", pageStart);
        source.put("page_end", pageEnd);
        source.put("source_block_ids", sourceBlockIds);
        source.put("content_type", contentType);
        source.put("parser_version", parserVersion);
        source.put("asset_refs", assetRefs);
        return source;
    }

    public Metadata toMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source_doc_id", nullToEmpty(sourceDocId));
        metadata.put("knowledge_base_id", nullToEmpty(knowledgeBaseId));
        metadata.put("title", nullToEmpty(title));
        metadata.put("storage_name", nullToEmpty(storageName));
        metadata.put("chunk_index", nullToEmpty(chunkIndex));
        metadata.put("total_chunks", nullToEmpty(totalChunks));
        metadata.put("file_type", nullToEmpty(fileType));
        metadata.put("created_at", nullToEmpty(createdAt));
        metadata.put("ingest_version", nullToEmpty(ingestVersion));
        metadata.put("ingest_job_id", nullToEmpty(ingestJobId));
        metadata.put("heading_path", nullToEmpty(headingPath));
        metadata.put("page_start", nullToEmpty(pageStart));
        metadata.put("page_end", nullToEmpty(pageEnd));
        metadata.put("source_block_ids", nullToEmpty(sourceBlockIds));
        metadata.put("content_type", nullToEmpty(contentType));
        metadata.put("parser_version", nullToEmpty(parserVersion));
        metadata.put("asset_refs", nullToEmpty(assetRefs));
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
