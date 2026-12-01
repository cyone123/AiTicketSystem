package com.smartticket.ai.elasticsearch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.entity.SourceDocument;
import com.smartticket.properties.ElasticsearchProperties;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class ElasticsearchChunkIndexService {

    private static final String EMBEDDING_FIELD = "embedding";
    private static final MediaType NDJSON = new MediaType(
            "application", "x-ndjson", StandardCharsets.UTF_8
    );

    private final ElasticsearchProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public ElasticsearchChunkIndexService(ElasticsearchProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = buildClient(properties);
    }

    public void ensureIndex() {
        try {
            restClient.head()
                    .uri("/{index}", properties.getIndexName())
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 404) {
                throw e;
            }
            log.info("Creating Elasticsearch RAG chunk index: {}", properties.getIndexName());
            try {
                restClient.put()
                        .uri("/{index}", properties.getIndexName())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(indexDefinition())
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientResponseException createError) {
                JsonNode response = createError.getResponseBodyAs(JsonNode.class);
                if (response == null || !"resource_already_exists_exception"
                        .equals(response.path("error").path("type").asText())) {
                    throw createError;
                }
            }
        }
    }

    public void bulkIndex(SourceDocument sourceDocument, List<Embedding> embeddings, List<TextSegment> segments) {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < segments.size(); i++) {
            ElasticsearchChunkDocument document = ElasticsearchChunkDocument.fromSegment(sourceDocument, segments.get(i));
            float[] vector = embeddings.get(i).vector();
            if (vector.length != properties.getVectorDimensions()) {
                throw new IllegalStateException("Embedding向量维度与Elasticsearch索引配置不一致: "
                        + vector.length + " != " + properties.getVectorDimensions());
            }
            body.append(toJson(Map.of("index", Map.of(
                    "_id", document.getId()
            )))).append('\n');
            Map<String, Object> source = document.toSource();
            source.put(EMBEDDING_FIELD, vector);
            body.append(toJson(source)).append('\n');
        }

        JsonNode result = restClient.post()
                .uri("/{index}/_bulk", properties.getIndexName())
                .contentType(NDJSON)
                // Pass bytes explicitly so StringHttpMessageConverter cannot fall back to ISO-8859-1.
                .body(body.toString().getBytes(StandardCharsets.UTF_8))
                .retrieve()
                .body(JsonNode.class);
        if (result == null || !result.path("errors").isBoolean() || result.path("items").size() != segments.size()) {
            throw new IllegalStateException("Elasticsearch Bulk 返回的写入结果不完整");
        }
        if (result.path("errors").asBoolean()) {
            for (JsonNode item : result.path("items")) {
                JsonNode index = item.path("index");
                if (index.has("error")) {
                    throw new IllegalStateException("Elasticsearch Bulk 写入失败，chunk=" + index.path("_id").asText()
                            + "，status=" + index.path("status").asInt()
                            + "，type=" + index.path("error").path("type").asText());
                }
            }
            throw new IllegalStateException("Elasticsearch Bulk 写入失败");
        }
        log.debug("Indexed {} chunks into Elasticsearch index {}", segments.size(), properties.getIndexName());
    }

    public void refreshIndex() {
        JsonNode result = restClient.post()
                .uri("/{index}/_refresh", properties.getIndexName())
                .retrieve()
                .body(JsonNode.class);
        JsonNode failedShards = result == null ? null : result.path("_shards").path("failed");
        if (failedShards == null || failedShards.asInt(-1) != 0) {
            throw new IllegalStateException("Elasticsearch 刷新索引失败");
        }
    }

    public List<ElasticsearchChunkDocument> search(String query, int maxResults) {
        if (!StringUtils.hasText(query) || maxResults <= 0) {
            return List.of();
        }
        ensureIndex();
        Map<String, Object> request = Map.of(
                "size", maxResults,
                "query", Map.of("match", Map.of("text", Map.of("query", query)))
        );
        return executeSearch(request);
    }

    public List<ElasticsearchChunkDocument> search(String query, int maxResults,
                                                   List<String> knowledgeBaseIds) {
        if (!StringUtils.hasText(query) || maxResults <= 0
                || knowledgeBaseIds == null || knowledgeBaseIds.isEmpty()) {
            return List.of();
        }
        ensureIndex();
        Map<String, Object> request = Map.of(
                "size", maxResults,
                "query", Map.of("bool", Map.of(
                        "must", List.of(Map.of("match", Map.of("text", Map.of("query", query)))),
                        "filter", List.of(exactTermsFilter("knowledge_base_id", knowledgeBaseIds))
                ))
        );

        return executeSearch(request);
    }

    public List<ElasticsearchChunkDocument> searchVector(float[] vector, int maxResults, double minScore,
                                                          List<String> knowledgeBaseIds) {
        ensureIndex();
        return executeSearch(vectorSearchRequest(vector, maxResults, minScore, knowledgeBaseIds));
    }

    Map<String, Object> vectorSearchRequest(float[] vector, int maxResults, double minScore,
                                             List<String> knowledgeBaseIds) {
        Map<String, Object> knn = new LinkedHashMap<>();
        knn.put("field", EMBEDDING_FIELD);
        knn.put("query_vector", vector);
        knn.put("k", maxResults);
        knn.put("num_candidates", Math.min(10_000L, maxResults * 10L));
        knn.put("filter", Map.of("terms", Map.of("knowledge_base_id", knowledgeBaseIds)));
        return Map.of("size", maxResults, "min_score", minScore, "knn", knn);
    }

    private List<ElasticsearchChunkDocument> executeSearch(Map<String, Object> request) {
        Map<String, Object> response = restClient.post()
                .uri("/{index}/_search?allow_partial_search_results=false", properties.getIndexName())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {
                });

        return parseHits(response);
    }

    public List<ElasticsearchChunkDocument> listBySourceDocument(Long documentId, String ingestVersion, int maxResults) {
        if (documentId == null || maxResults <= 0) {
            return List.of();
        }
        ensureIndex();
        return executeSearch(listBySourceDocumentRequest(documentId, ingestVersion, maxResults));
    }

    public void deleteBySourceDocumentId(Long documentId) {
        if (documentId == null) {
            return;
        }
        ensureIndex();
        deleteMatching(deleteBySourceDocumentRequest(documentId));
        log.info("Deleted Elasticsearch chunks for source_doc_id={}", documentId);
    }

    private RestClient buildClient(ElasticsearchProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutSeconds = properties.getTimeoutSeconds() == null ? 5 : properties.getTimeoutSeconds();
        int timeoutMillis = (int) Duration.ofSeconds(timeoutSeconds).toMillis();
        requestFactory.setConnectTimeout(timeoutMillis);
        requestFactory.setReadTimeout(timeoutMillis);

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory);

        if (StringUtils.hasText(properties.getUsername())) {
            String token = Base64.getEncoder().encodeToString(
                    (properties.getUsername() + ":" + nullToEmpty(properties.getPassword()))
                            .getBytes(StandardCharsets.UTF_8)
            );
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + token);
        }

        return builder.build();
    }

    Map<String, Object> indexDefinition() {
        Map<String, Object> textMapping = new LinkedHashMap<>();
        textMapping.put("type", "text");
        textMapping.put("analyzer", properties.getAnalyzer());

        Map<String, Object> propertiesMapping = new LinkedHashMap<>();
        propertiesMapping.put("text", textMapping);
        propertiesMapping.put(EMBEDDING_FIELD, Map.of(
                "type", "dense_vector",
                "dims", properties.getVectorDimensions(),
                "index", true,
                "similarity", "cosine",
                "index_options", Map.of("type", "hnsw")
        ));
        propertiesMapping.put("source_doc_id", Map.of("type", "keyword"));
        propertiesMapping.put("knowledge_base_id", Map.of("type", "keyword"));
        propertiesMapping.put("title", Map.of("type", "keyword"));
        propertiesMapping.put("storage_name", Map.of("type", "keyword"));
        propertiesMapping.put("chunk_index", Map.of("type", "keyword"));
        propertiesMapping.put("total_chunks", Map.of("type", "keyword"));
        propertiesMapping.put("file_type", Map.of("type", "keyword"));
        propertiesMapping.put("created_at", Map.of("type", "keyword"));
        propertiesMapping.put("ingest_version", Map.of("type", "keyword"));
        propertiesMapping.put("ingest_job_id", Map.of("type", "keyword"));

        propertiesMapping.put("heading_path", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("page_start", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("page_end", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("source_block_ids", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("content_type", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("parser_version", Map.of("type", "keyword", "index", false));
        propertiesMapping.put("asset_refs", Map.of("type", "keyword", "index", false));
        return Map.of("mappings", Map.of("properties", propertiesMapping));
    }

    Map<String, Object> deleteBySourceDocumentRequest(Long documentId) {
        return Map.of(
                "query", exactTermFilter("source_doc_id", documentId.toString())
        );
    }

    public void deleteByIngestVersion(String ingestVersion) {
        if (!StringUtils.hasText(ingestVersion)) {
            return;
        }
        ensureIndex();
        deleteMatching(deleteByIngestVersionRequest(ingestVersion));
        log.info("Deleted Elasticsearch chunks for ingest_version={}", ingestVersion);
    }

    private void deleteMatching(Map<String, Object> request) {
        // A failed Bulk can leave successful items that are still invisible to delete-by-query.
        refreshIndex();
        JsonNode result = restClient.post()
                .uri("/{index}/_delete_by_query?refresh=true&conflicts=proceed", properties.getIndexName())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        if (result == null || result.path("timed_out").asBoolean(true)
                || result.path("version_conflicts").asLong() != 0 || !result.path("failures").isEmpty()) {
            throw new IllegalStateException("Elasticsearch 清理索引未完成");
        }
    }

    Map<String, Object> deleteByIngestVersionRequest(String ingestVersion) {
        return Map.of(
                "query", exactTermFilter("ingest_version", ingestVersion)
        );
    }

    Map<String, Object> listBySourceDocumentRequest(Long documentId, String ingestVersion, int maxResults) {
        List<Map<String, Object>> filters = new ArrayList<>();
        filters.add(exactTermFilter("source_doc_id", documentId.toString()));
        if (StringUtils.hasText(ingestVersion)) {
            filters.add(exactTermFilter("ingest_version", ingestVersion));
        }
        return Map.of(
                "size", maxResults,
                "query", Map.of("bool", Map.of("filter", filters))
        );
    }

    private Map<String, Object> exactTermFilter(String field, String value) {
        return Map.of("bool", Map.of(
                "should", List.of(
                        Map.of("term", Map.of(field, value)),
                        Map.of("term", Map.of(field + ".keyword", value))
                ),
                "minimum_should_match", 1
        ));
    }

    private Map<String, Object> exactTermsFilter(String field, List<String> values) {
        return Map.of("bool", Map.of(
                "should", List.of(
                        Map.of("terms", Map.of(field, values)),
                        Map.of("terms", Map.of(field + ".keyword", values))
                ),
                "minimum_should_match", 1
        ));
    }

    @SuppressWarnings("unchecked")
    private List<ElasticsearchChunkDocument> parseHits(Map<String, Object> response) {
        if (response == null) {
            return List.of();
        }
        Object hitsObject = response.get("hits");
        if (!(hitsObject instanceof Map<?, ?> hitsMap)) {
            return List.of();
        }
        Object itemsObject = hitsMap.get("hits");
        if (!(itemsObject instanceof List<?> items)) {
            return List.of();
        }

        List<ElasticsearchChunkDocument> documents = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> itemMap)) {
                continue;
            }
            Object sourceObject = itemMap.get("_source");
            if (!(sourceObject instanceof Map<?, ?> source)) {
                continue;
            }
            documents.add(ElasticsearchChunkDocument.builder()
                    .id(asString(itemMap.get("_id")))
                    .score(asDouble(itemMap.get("_score")))
                    .text(asString(source.get("text")))
                    .sourceDocId(asString(source.get("source_doc_id")))
                    .knowledgeBaseId(asString(source.get("knowledge_base_id")))
                    .title(asString(source.get("title")))
                    .storageName(asString(source.get("storage_name")))
                    .chunkIndex(asString(source.get("chunk_index")))
                    .totalChunks(asString(source.get("total_chunks")))
                    .fileType(asString(source.get("file_type")))
                    .createdAt(asString(source.get("created_at")))
                    .ingestVersion(asString(source.get("ingest_version")))
                    .ingestJobId(asString(source.get("ingest_job_id")))
                    .headingPath(asString(source.get("heading_path")))
                    .pageStart(asString(source.get("page_start")))
                    .pageEnd(asString(source.get("page_end")))
                    .sourceBlockIds(asString(source.get("source_block_ids")))
                    .contentType(asString(source.get("content_type")))
                    .parserVersion(asString(source.get("parser_version")))
                    .assetRefs(asString(source.get("asset_refs")))
                    .build());
        }
        return documents;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize Elasticsearch request", e);
        }
    }

    private static String asString(Object value) {
        return value == null ? "" : value.toString();
    }

    private static Double asDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
