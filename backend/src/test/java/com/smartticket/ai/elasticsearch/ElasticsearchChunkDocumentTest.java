package com.smartticket.ai.elasticsearch;

import com.smartticket.ai.preprocessor.DocumentMetadataBuilder;
import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ElasticsearchChunkDocumentTest {

    @Test
    void fromSegmentPreservesTextAndMetadata() {
        SourceDocument sourceDocument = new SourceDocument(
                7L,
                "handbook.pdf",
                "stored-handbook.pdf",
                LocalDateTime.now(),
                0
        );
        sourceDocument.setKnowledgeBaseId(12L);
        TextSegment segment = TextSegment.from(
                "奖学金申请条件",
                DocumentMetadataBuilder.build(sourceDocument, 3, 12)
        );

        ElasticsearchChunkDocument document = ElasticsearchChunkDocument.fromSegment(sourceDocument, segment);
        Map<String, Object> source = document.toSource();

        assertEquals("7:3", document.getId());
        assertEquals("奖学金申请条件", source.get("text"));
        assertEquals("7", source.get("source_doc_id"));
        assertEquals("12", source.get("knowledge_base_id"));
        assertEquals("handbook.pdf", source.get("title"));
        assertEquals("stored-handbook.pdf", source.get("storage_name"));
        assertEquals("3", source.get("chunk_index"));
        assertEquals("12", source.get("total_chunks"));
        assertEquals(".pdf", source.get("file_type"));
        assertEquals("7", document.toMetadata().getString("source_doc_id"));
        assertEquals("12", document.toMetadata().getString("knowledge_base_id"));
        assertEquals("3", document.toMetadata().getString("chunk_index"));
    }
}
