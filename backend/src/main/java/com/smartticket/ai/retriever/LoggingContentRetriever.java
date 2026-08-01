package com.smartticket.ai.retriever;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
public class LoggingContentRetriever implements ContentRetriever {

    private final String name;
    private final ContentRetriever delegate;
    private final RagTraceCollector collector;

    public LoggingContentRetriever(String name, ContentRetriever delegate) {
        this(name, delegate, null);
    }

    public LoggingContentRetriever(String name, ContentRetriever delegate, RagTraceCollector collector) {
        this.name = name;
        this.delegate = delegate;
        this.collector = collector;
    }

    @Override
    public List<Content> retrieve(Query query) {
        List<Content> contents = delegate.retrieve(query);
        RagTraceCollector activeCollector = collector != null ? collector : RagTraceContext.current();
        if (activeCollector != null) {
            activeCollector.recordRetrieverHits(name, query.text(), contents);
        }
        log.info("{} retriever returned {} hits", name, contents.size());
        return contents;
    }
}
