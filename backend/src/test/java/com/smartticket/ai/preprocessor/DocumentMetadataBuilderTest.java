package com.smartticket.ai.preprocessor;

import com.smartticket.entity.SourceDocument;
import dev.langchain4j.data.document.Metadata;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class DocumentMetadataBuilderTest {

    @Test
    void buildCreatesLangChain4jMetadata() {
        SourceDocument sourceDocument = new SourceDocument(
                7L,
                "faq.pdf",
                "stored-faq.pdf",
                LocalDateTime.now(),
                0
        );
        sourceDocument.setKnowledgeBaseId(12L);

        Metadata metadata = DocumentMetadataBuilder.build(sourceDocument, 2, 9);

        assertEquals("7", metadata.getString("source_doc_id"));
        assertEquals("12", metadata.getString("knowledge_base_id"));
        assertEquals("faq.pdf", metadata.getString("title"));
        assertEquals("stored-faq.pdf", metadata.getString("storage_name"));
        assertEquals("2", metadata.getString("chunk_index"));
        assertEquals("9", metadata.getString("total_chunks"));
        assertEquals(".pdf", metadata.getString("file_type"));
        assertNotNull(metadata.getString("created_at"));
    }
}
