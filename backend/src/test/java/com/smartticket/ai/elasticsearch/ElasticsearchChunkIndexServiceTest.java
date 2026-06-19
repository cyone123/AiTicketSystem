package com.smartticket.ai.elasticsearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.ElasticsearchProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ElasticsearchChunkIndexServiceTest {

    @Test
    void indexDefinitionUsesConfiguredTextAnalyzer() {
        ElasticsearchProperties properties = new ElasticsearchProperties();
        properties.setAnalyzer("ik_max_word");
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(properties, new ObjectMapper());

        Map<String, Object> definition = service.indexDefinition();
        Map<String, Object> mappings = map(definition.get("mappings"));
        Map<String, Object> fields = map(mappings.get("properties"));
        Map<String, Object> text = map(fields.get("text"));

        assertEquals("text", text.get("type"));
        assertEquals("ik_max_word", text.get("analyzer"));
    }

    @Test
    void deleteBySourceDocumentRequestTargetsSourceDocId() {
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                new ElasticsearchProperties(),
                new ObjectMapper()
        );

        Map<String, Object> request = service.deleteBySourceDocumentRequest(9);
        Map<String, Object> query = map(request.get("query"));
        Map<String, Object> term = map(query.get("term"));

        assertEquals("9", term.get("source_doc_id"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}
