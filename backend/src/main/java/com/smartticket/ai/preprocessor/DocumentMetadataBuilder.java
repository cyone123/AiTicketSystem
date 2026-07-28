package com.smartticket.ai.preprocessor;

import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Metadata;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 文档元数据构建器
 * 为TextSegment附加结构化元数据，便于检索追溯
 */
public class DocumentMetadataBuilder {

    /**
     * 构建chunk级别的元数据
     * @param sourceDocument 源文档实体
     * @param chunkIndex 当前chunk索引
     * @param totalChunks 总chunk数量
     * @return Metadata对象
     */
    public static Metadata build(SourceDocument sourceDocument, int chunkIndex, int totalChunks) {
        return build(sourceDocument, chunkIndex, totalChunks, null, null);
    }

    public static Metadata build(SourceDocument sourceDocument,
                                 int chunkIndex,
                                 int totalChunks,
                                 String ingestVersion,
                                 Long ingestJobId) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source_doc_id", Objects.toString(sourceDocument.getId(), ""));
        metadata.put("knowledge_base_id", Objects.toString(sourceDocument.getKnowledgeBaseId(), ""));
        metadata.put("title", Objects.toString(sourceDocument.getTitle(), ""));
        metadata.put("storage_name", Objects.toString(sourceDocument.getStorageName(), ""));
        metadata.put("chunk_index", String.valueOf(chunkIndex));
        metadata.put("total_chunks", String.valueOf(totalChunks));
        metadata.put("file_type", extractFileExtension(sourceDocument.getTitle()));
        metadata.put("created_at", Instant.now().toString());
        if (ingestVersion != null && !ingestVersion.isBlank()) {
            metadata.put("ingest_version", ingestVersion);
        }
        if (ingestJobId != null) {
            metadata.put("ingest_job_id", String.valueOf(ingestJobId));
        }

        return Metadata.from(metadata);
    }

    /**
     * 提取文件扩展名
     */
    private static String extractFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "unknown";
        }
        return filename.substring(filename.lastIndexOf("."));
    }
}
