package com.smartticket.ai.elasticsearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.router.KnowledgeBaseRetrieverFactory;
import com.smartticket.entity.SourceDocument;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
        assertEquals("dense_vector", map(fields.get("embedding")).get("type"));
        assertEquals(1024, map(fields.get("embedding")).get("dims"));
        assertEquals("cosine", map(fields.get("embedding")).get("similarity"));
        assertEquals(Map.of("type", "hnsw"), map(fields.get("embedding")).get("index_options"));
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
        AtomicReference<String> response = new AtomicReference<>(
                """
                {"errors":false,"items":[{"index":{"status":201}}]}
                """);
        server.createContext("/", exchange -> respond(exchange, requestBody, contentType, response.get()));
        server.start();

        try {
            ElasticsearchProperties properties = new ElasticsearchProperties();
            properties.setVectorDimensions(2);
            properties.setBaseUrl("http://localhost:" + server.getAddress().getPort());
            properties.setIndexName("smartticket-rag-chunks");
            ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
                    properties,
                    new ObjectMapper()
            );

            SourceDocument source = document(1L, 7L);
            List<Embedding> embeddings = List.of(Embedding.from(new float[]{1.0f, 0.0f}));
            List<TextSegment> segments = List.of(segment("\u5956\u5b66\u91d1\u7533\u8bf7\u6761\u4ef6", "test-v1"));
            service.bulkIndex(source, embeddings, segments);

            assertNotNull(requestBody.get());
            String payload = new String(requestBody.get(), StandardCharsets.UTF_8);
            assertTrue(payload.contains("\u5956\u5b66\u91d1\u7533\u8bf7\u6761\u4ef6"));
            assertTrue(payload.contains("\"embedding\":[1.0,0.0]"));
            assertTrue(contentType.get().toLowerCase().contains("charset=utf-8"));

            response.set("""
                    {"errors":true,"items":[{"index":{"_id":"1:test-v1:0","status":400,
                    "error":{"type":"document_parsing_exception"}}}]}
                    """);
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> service.bulkIndex(source, embeddings, segments));
            assertTrue(failure.getMessage().contains("1:test-v1:0"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AITICKET_ES_SMOKE_URL", matches = ".+")
    void searchesAndDeletesUnifiedChunksOnElasticsearch() {
        ElasticsearchProperties properties = new ElasticsearchProperties();
        properties.setBaseUrl(System.getenv("AITICKET_ES_SMOKE_URL"));
        properties.setIndexName("aiticket-rag-smoke-" + UUID.randomUUID());
        properties.setAnalyzer("smartcn");
        ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(properties, new ObjectMapper());
        service.ensureIndex();

        try {
            float[] queryVector = new float[1024];
            queryVector[0] = 1;
            List<Embedding> embeddings = List.of(Embedding.from(queryVector));
            SourceDocument ready = document(1L, 7L);
            ready.setReadyIngestVersion("test-v1");
            service.bulkIndex(ready, embeddings, List.of(segment("奖学金申请条件", "test-v1")));
            service.bulkIndex(document(2L, 8L), embeddings, List.of(segment("奖学金申请材料", "test-v2")));
            service.refreshIndex();

            assertEquals(List.of("1:test-v1:0"),
                    service.searchVector(queryVector, 8, 0.9, List.of("7")).stream()
                            .map(ElasticsearchChunkDocument::getId).toList());
            assertEquals(List.of("1:test-v1:0"),
                    service.search("奖学金", 8, List.of("7")).stream().map(ElasticsearchChunkDocument::getId).toList());
            assertEquals(1, service.listBySourceDocument(1L, "test-v1", 8).size());

            service.bulkIndex(ready, embeddings, List.of(segment("奖学金草稿", "staged")));
            service.refreshIndex();
            SourceDocumentMapper sourceDocumentMapper = mock(SourceDocumentMapper.class);
            when(sourceDocumentMapper.selectBatchIds(Set.of(1L))).thenReturn(List.of(ready));
            EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
            when(embeddingModel.embed("奖学金")).thenReturn(Response.from(embeddings.getFirst()));
            var retrievers = new KnowledgeBaseRetrieverFactory(
                    embeddingModel, service, new HybridRetrievalProperties(), sourceDocumentMapper
            ).create(Set.of(7L), null);
            for (var retriever : retrievers) {
                assertEquals(List.of("奖学金申请条件"),
                        retriever.retrieve(Query.from("奖学金")).stream().map(hit -> hit.textSegment().text()).toList());
            }
            service.deleteByIngestVersion("staged");

            service.bulkIndex(document(3L, 7L), embeddings, List.of(segment("未发布的片段", "abandoned")));
            service.deleteByIngestVersion("abandoned");
            assertTrue(service.listBySourceDocument(3L, "abandoned", 8).isEmpty());

            service.deleteByIngestVersion("test-v1");
            assertTrue(service.searchVector(queryVector, 8, 0, List.of("7")).isEmpty());
            assertTrue(service.search("奖学金", 8, List.of("7")).isEmpty());
            assertEquals(1, service.searchVector(queryVector, 8, 0, List.of("8")).size());
            service.deleteBySourceDocumentId(2L);
            assertTrue(service.searchVector(queryVector, 8, 0, List.of("8")).isEmpty());
        } finally {
            RestClient.create(properties.getBaseUrl()).delete()
                    .uri("/{index}", properties.getIndexName()).retrieve().toBodilessEntity();
        }
    }

    private static SourceDocument document(Long id, Long knowledgeBaseId) {
        SourceDocument document = new SourceDocument();
        document.setId(id);
        document.setKnowledgeBaseId(knowledgeBaseId);
        return document;
    }

    private static TextSegment segment(String text, String version) {
        return TextSegment.from(text, Metadata.from(Map.of("ingest_version", version, "chunk_index", "0")));
    }

    private static void respond(HttpExchange exchange,
                                AtomicReference<byte[]> requestBody,
                                AtomicReference<String> contentType, String responseJson) throws IOException {
        try {
            byte[] body = exchange.getRequestBody().readAllBytes();
            if ("POST".equals(exchange.getRequestMethod())
                    && exchange.getRequestURI().getPath().endsWith("/_bulk")) {
                requestBody.set(body);
                contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            }
            byte[] response = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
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
