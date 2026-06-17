package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.segment.TextSegment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 文本片段去重工具
 * 防止重复内容污染向量库
 */
public class ChunkDeduplicator {

    private final TextCleaner textCleaner;

    public ChunkDeduplicator(TextCleaner textCleaner) {
        this.textCleaner = textCleaner;
    }

    /**
     * 基于内容哈希的去重
     * @param segments 原始片段列表
     * @return 去重后的片段列表
     */
    public List<TextSegment> deduplicate(List<TextSegment> segments) {
        Set<String> seenHashes = new HashSet<>();
        List<TextSegment> uniqueSegments = new ArrayList<>();

        for (TextSegment segment : segments) {
            String text = segment.text();
            String hash = textCleaner.calculateHash(text);

            if (seenHashes.add(hash)) {
                uniqueSegments.add(segment);
            }
        }

        return uniqueSegments;
    }

    /**
     * 获取去重统计信息
     */
    public DeduplicationStats getStats(int originalCount, int uniqueCount) {
        return new DeduplicationStats(originalCount, uniqueCount);
    }

    public static class DeduplicationStats {
        private final int originalCount;
        private final int uniqueCount;
        private final int duplicatesRemoved;

        public DeduplicationStats(int originalCount, int uniqueCount) {
            this.originalCount = originalCount;
            this.uniqueCount = uniqueCount;
            this.duplicatesRemoved = originalCount - uniqueCount;
        }

        public int getOriginalCount() {
            return originalCount;
        }

        public int getUniqueCount() {
            return uniqueCount;
        }

        public int getDuplicatesRemoved() {
            return duplicatesRemoved;
        }

        @Override
        public String toString() {
            return String.format("去重统计: 原始=%d, 保留=%d, 移除=%d",
                    originalCount, uniqueCount, duplicatesRemoved);
        }
    }
}
