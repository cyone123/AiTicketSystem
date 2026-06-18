package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrioritySeparatorDocumentSplitterTest {

    @Test
    void splitPrefersEarlierSeparators() {
        PrioritySeparatorDocumentSplitter splitter = new PrioritySeparatorDocumentSplitter(
                10,
                0,
                new String[]{"\n\n", "。"}
        );

        Document document = Document.from("第一段内容。\n\n第二段内容很长。第三句内容。");

        List<TextSegment> segments = splitter.split(document);

        assertEquals(3, segments.size());
        assertEquals("第一段内容。", segments.get(0).text());
        assertEquals("第二段内容很长。", segments.get(1).text());
        assertEquals("第三句内容。", segments.get(2).text());
    }

    @Test
    void splitFallsBackToWindowWhenSeparatorsAreMissing() {
        PrioritySeparatorDocumentSplitter splitter = new PrioritySeparatorDocumentSplitter(
                5,
                1,
                new String[]{"\n\n", "。"}
        );

        List<TextSegment> segments = splitter.split(Document.from("abcdefghijk"));

        assertEquals(3, segments.size());
        assertEquals("abcde", segments.get(0).text());
        assertEquals("efghi", segments.get(1).text());
        assertEquals("ijk", segments.get(2).text());
    }

    @Test
    void splitKeepsDocumentMetadata() {
        Document document = Document.from("第一段。\n\n第二段。");
        document.metadata().put("source", "test");
        PrioritySeparatorDocumentSplitter splitter = new PrioritySeparatorDocumentSplitter(
                5,
                0,
                new String[]{"\n\n", "。"}
        );

        List<TextSegment> segments = splitter.split(document);

        assertTrue(segments.stream()
                .allMatch(segment -> "test".equals(segment.metadata().getString("source"))));
    }
}
