package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Chunk去重工具测试
 */
class ChunkDeduplicatorTest {

    private ChunkDeduplicator deduplicator;
    private TextCleaner textCleaner;

    @BeforeEach
    void setUp() {
        textCleaner = new TextCleaner();
        deduplicator = new ChunkDeduplicator(textCleaner);
    }

    @Test
    void testDeduplicateIdenticalSegments() {
        TextSegment seg1 = TextSegment.from("相同内容");
        TextSegment seg2 = TextSegment.from("相同内容");
        TextSegment seg3 = TextSegment.from("不同内容");

        List<TextSegment> segments = Arrays.asList(seg1, seg2, seg3);
        List<TextSegment> result = deduplicator.deduplicate(segments);

        assertEquals(2, result.size());
        assertTrue(result.contains(seg1) || result.contains(seg2));
        assertTrue(result.contains(seg3));
    }

    @Test
    void testDeduplicateAllUnique() {
        TextSegment seg1 = TextSegment.from("内容1");
        TextSegment seg2 = TextSegment.from("内容2");
        TextSegment seg3 = TextSegment.from("内容3");

        List<TextSegment> segments = Arrays.asList(seg1, seg2, seg3);
        List<TextSegment> result = deduplicator.deduplicate(segments);

        assertEquals(3, result.size());
    }

    @Test
    void testDeduplicateAllDuplicates() {
        TextSegment seg1 = TextSegment.from("全部相同");
        TextSegment seg2 = TextSegment.from("全部相同");
        TextSegment seg3 = TextSegment.from("全部相同");

        List<TextSegment> segments = Arrays.asList(seg1, seg2, seg3);
        List<TextSegment> result = deduplicator.deduplicate(segments);

        assertEquals(1, result.size());
    }

    @Test
    void testGetStats() {
        var stats = deduplicator.getStats(100, 75);

        assertEquals(100, stats.getOriginalCount());
        assertEquals(75, stats.getUniqueCount());
        assertEquals(25, stats.getDuplicatesRemoved());
        assertTrue(stats.toString().contains("去重统计"));
    }
}
