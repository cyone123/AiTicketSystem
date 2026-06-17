package com.smartticket.ai.preprocessor;

import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Metadata;

import java.time.Instant;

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
        return Metadata.from(
            "source_doc_id", sourceDocument.getId().toString(),
            "title", sourceDocument.getTitle(),
            "storage_name", sourceDocument.getStorageName(),
            "chunk_index", String.valueOf(chunkIndex),
            "total_chunks", String.valueOf(totalChunks),
            "file_type", extractFileExtension(sourceDocument.getTitle()),
            "created_at", Instant.now().toString()
        );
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
