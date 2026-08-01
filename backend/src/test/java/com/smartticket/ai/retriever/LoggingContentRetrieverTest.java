package com.smartticket.ai.retriever;

import com.smartticket.ai.trace.RagTraceCollector;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoggingContentRetrieverTest {

    @Test
    void recordsHitsOnWorkerThreadUsingExplicitRequestCollector() throws Exception {
        RagTraceCollector collector = new RagTraceCollector();
        Content content = Content.from(TextSegment.from("body", Metadata.from(Map.of(
                "source_doc_id", "42",
                "chunk_index", "7"
        ))));
        ContentRetriever retriever = new LoggingContentRetriever(
                "Vector",
                query -> List.of(content),
                collector
        );

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<List<Content>> result = executor.submit(() -> retriever.retrieve(Query.from("question")));

            assertEquals(List.of(content), result.get());
            assertEquals("[{\"rank\":1,\"chunkId\":\"42:7\"}]", collector.vectorHitsJson());
            assertEquals("body", collector.getRetrievedContexts().get(0).getText());
        } finally {
            executor.shutdownNow();
        }
    }
}
