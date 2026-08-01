package com.smartticket.ai.elasticsearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.ElasticsearchProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        assertEquals("keyword", map(fields.get("ingest_version")).get("type"));
        assertEquals("keyword", map(fields.get("ingest_job_id")).get("type"));
        assertEquals("keyword", map(fields.get("knowledge_base_id")).get("type"));
    }

    @Test
    void deleteBySourceDocumentRequestTargetsSourceDocId() {
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                new ElasticsearchProperties(),
                new ObjectMapper()
        );

        Map<String, Object> request = service.deleteBySourceDocumentRequest(9L);
        assertCompatibleExactFilter(map(request.get("query")), "source_doc_id", "9");
    }

    @Test
    void deleteByIngestVersionRequestTargetsIngestVersion() {
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                new ElasticsearchProperties(),
                new ObjectMapper()
        );

        Map<String, Object> request = service.deleteByIngestVersionRequest("v1");
        assertCompatibleExactFilter(map(request.get("query")), "ingest_version", "v1");
    }

    @Test
    void listBySourceDocumentRequestSupportsCurrentAndLegacyVersionMappings() {
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                new ElasticsearchProperties(),
                new ObjectMapper()
        );

        Map<String, Object> request = service.listBySourceDocumentRequest(9L, "version-1", 2000);
        Map<String, Object> query = map(request.get("query"));
        List<?> filters = (List<?>) map(query.get("bool")).get("filter");

        assertEquals(2, filters.size());
        assertCompatibleExactFilter(map(filters.get(0)), "source_doc_id", "9");
        assertCompatibleExactFilter(map(filters.get(1)), "ingest_version", "version-1");
    }

    @Test
    void bulkUpsertWritesChineseAsUtf8Ndjson() throws IOException {
        AtomicReference<byte[]> requestBody = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> respond(exchange, requestBody, contentType));
        server.start();

        try {
            ElasticsearchProperties properties = new ElasticsearchProperties();
            properties.setEnabled(true);
            properties.setBaseUrl("http://localhost:" + server.getAddress().getPort());
            properties.setIndexName("smartticket-rag-chunks");
            ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                    properties,
                    new ObjectMapper()
            );

            service.bulkUpsert(List.of(ElasticsearchChunkDocument.builder()
                    .id("doc:0")
                    .text("\u5956\u5b66\u91d1\u7533\u8bf7\u6761\u4ef6")
                    .build()));

            assertNotNull(requestBody.get());
            String payload = new String(requestBody.get(), StandardCharsets.UTF_8);
            assertTrue(payload.contains("\u5956\u5b66\u91d1\u7533\u8bf7\u6761\u4ef6"));
            assertTrue(contentType.get().toLowerCase().contains("charset=utf-8"));
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange,
                                AtomicReference<byte[]> requestBody,
                                AtomicReference<String> contentType) throws IOException {
        try {
            byte[] body = exchange.getRequestBody().readAllBytes();
            if ("POST".equals(exchange.getRequestMethod())
                    && "/_bulk".equals(exchange.getRequestURI().getPath())) {
                requestBody.set(body);
                contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            }
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
        } finally {
            exchange.close();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private void assertCompatibleExactFilter(Map<String, Object> filter, String field, String value) {
        Map<String, Object> bool = map(filter.get("bool"));
        List<?> should = (List<?>) bool.get("should");
        assertEquals(2, should.size());
        assertTrue(should.stream().map(this::map)
                .map(item -> map(item.get("term")))
                .anyMatch(term -> value.equals(term.get(field))));
        assertTrue(should.stream().map(this::map)
                .map(item -> map(item.get("term")))
                .anyMatch(term -> value.equals(term.get(field + ".keyword"))));
        assertEquals(1, bool.get("minimum_should_match"));
    }
}
