package com.smartticket.ai.preprocessor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片策略配置测试
 */
class ChunkingStrategyTest {

    @Test
    void testPdfStrategy() {
        ChunkingStrategy strategy = ChunkingStrategy.forPDF();

        assertEquals(800, strategy.getChunkSize());
        assertEquals(100, strategy.getOverlapSize());
        assertTrue(strategy.getSeparators().length > 0);
        assertEquals("\n\n", strategy.getSeparators()[0]);
    }

    @Test
    void testWordStrategy() {
        ChunkingStrategy strategy = ChunkingStrategy.forWord();

        assertEquals(600, strategy.getChunkSize());
        assertEquals(80, strategy.getOverlapSize());
    }

    @Test
    void testTextStrategy() {
        ChunkingStrategy strategy = ChunkingStrategy.forText();

        assertEquals(100, strategy.getChunkSize());
        assertEquals(20, strategy.getOverlapSize());
    }

    @Test
    void testMarkdownStrategy() {
        ChunkingStrategy strategy = ChunkingStrategy.forMarkdown();

        assertEquals(600, strategy.getChunkSize());
        String[] separators = strategy.getSeparators();
        assertEquals("\n## ", separators[0]); // Markdown标题优先
    }

    @Test
    void testDefaultStrategy() {
        ChunkingStrategy strategy = ChunkingStrategy.defaultStrategy();

        assertNotNull(strategy);
        assertEquals(100, strategy.getChunkSize());
    }

    @Test
    void testChineseSeparators() {
        ChunkingStrategy strategy = ChunkingStrategy.forText();
        String[] separators = strategy.getSeparators();

        // 验证包含中文标点
        boolean hasChinesePunctuation = false;
        for (String sep : separators) {
            if (sep.equals("。") || sep.equals("！") || sep.equals("？")) {
                hasChinesePunctuation = true;
                break;
            }
        }
        assertTrue(hasChinesePunctuation, "策略应包含中文标点分隔符");
    }
}
