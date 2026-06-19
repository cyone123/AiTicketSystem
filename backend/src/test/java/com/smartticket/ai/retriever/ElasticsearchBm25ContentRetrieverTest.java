package com.smartticket.ai.retriever;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkDocument;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.properties.ElasticsearchProperties;
import com.smartticket.properties.HybridRetrievalProperties;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ElasticsearchBm25ContentRetrieverTest {

    @Test
    void retrieveConvertsElasticsearchHitsToLangChainContent() {
        HybridRetrievalProperties hybridProperties = new HybridRetrievalProperties();
        hybridProperties.setBm25MaxResults(2);

        ElasticsearchBm25ContentRetriever retriever = new ElasticsearchBm25ContentRetriever(
                new FakeChunkIndexService(List.of(
                        ElasticsearchChunkDocument.builder()
                                .id("7:1")
                                .text("学生奖学金申请条件")
                                .sourceDocId("7")
                                .title("handbook.pdf")
                                .chunkIndex("1")
                                .build()
                )),
                hybridProperties
        );

        List<Content> contents = retriever.retrieve(Query.from("奖学金"));

        assertEquals(1, contents.size());
        assertEquals("学生奖学金申请条件", contents.get(0).textSegment().text());
        assertEquals("7", contents.get(0).textSegment().metadata().getString("source_doc_id"));
        assertEquals("1", contents.get(0).textSegment().metadata().getString("chunk_index"));
    }

    private static class FakeChunkIndexService extends ElasticsearchChunkIndexService {

        private final List<ElasticsearchChunkDocument> documents;

        FakeChunkIndexService(List<ElasticsearchChunkDocument> documents) {
            super(new ElasticsearchProperties(), new ObjectMapper());
            this.documents = documents;
        }

        @Override
        public List<ElasticsearchChunkDocument> search(String query, int maxResults) {
            return documents.stream().limit(maxResults).toList();
        }
    }
}
