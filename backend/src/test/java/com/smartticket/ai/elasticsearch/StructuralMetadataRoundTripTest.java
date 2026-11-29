package com.smartticket.ai.elasticsearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.entity.SourceDocument;
import com.smartticket.properties.ElasticsearchProperties;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class StructuralMetadataRoundTripTest {
    @Test
    void structuralMetadataSurvivesEsWriteSearchAndConversionBackToSegment() {
        Map<String, Object> structure = Map.of("heading_path", "制度 > 假期", "page_start", "2", "page_end", "3",
                "source_block_ids", "p2-b1,p3-b0", "content_type", "table", "parser_version", "4.1.0",
                "asset_refs", "images/a.png");
        var metadata = Metadata.from(structure); metadata.put("ingest_version", "ready-version");
        var source = new SourceDocument(); source.setId(1L); source.setKnowledgeBaseId(2L);
        var indexed = ElasticsearchChunkDocument.fromSegment(source, TextSegment.from("table", metadata));
        var service = new ElasticsearchChunkIndexService(new ElasticsearchProperties(), new ObjectMapper());
        Map<String, Object> response = Map.of("hits", Map.of("hits", List.of(Map.of("_id", indexed.getId(),
                "_score", 1, "_source", indexed.toSource()))));
        List<ElasticsearchChunkDocument> hits = ReflectionTestUtils.invokeMethod(service, "parseHits", response);
        assertNotNull(hits);
        structure.forEach((key, value) -> assertEquals(value, hits.getFirst().toMetadata().getString(key)));
        assertEquals("ready-version", hits.getFirst().toMetadata().getString("ingest_version"));
    }

    @Test
    void oldIndexDocumentsRemainReadableWithoutStructuralFields() {
        var service = new ElasticsearchChunkIndexService(new ElasticsearchProperties(), new ObjectMapper());
        List<ElasticsearchChunkDocument> hits = ReflectionTestUtils.invokeMethod(service, "parseHits",
                Map.of("hits", Map.of("hits", List.of(Map.of("_source", Map.of("text", "old chunk"))))));
        assertEquals("", hits.getFirst().toMetadata().getString("page_start"));
        assertEquals("old chunk", hits.getFirst().getText());
    }
}
