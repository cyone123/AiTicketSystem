package com.smartticket.ai.preprocessor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 文本清洗工具测试
 */
class TextCleanerTest {

    private TextCleaner textCleaner;

    @BeforeEach
    void setUp() {
        textCleaner = new TextCleaner();
    }

    @Test
    void testRemovePageNumbers() {
        String input = "这是第一页内容页码：1 继续内容 第 2 页 更多内容";
        String result = textCleaner.removeNoise(input);

        assertFalse(result.contains("页码：1"));
        assertFalse(result.contains("第 2 页"));
        assertTrue(result.contains("这是第一页内容"));
    }

    @Test
    void testRemoveUrls() {
        String input = "请访问 https://example.com 了解更多信息";
        String result = textCleaner.removeNoise(input);

        assertFalse(result.contains("https://example.com"));
        assertTrue(result.contains("[链接]"));
        assertTrue(result.contains("请访问"));
    }

    @Test
    void testNormalizeQuotes() {
        String input = "'单引号' \"中文引号\" 《书名号》";
        String result = textCleaner.normalize(input);

        assertTrue(result.contains("'单引号'"));
        assertTrue(result.contains("\"中文引号\""));
        assertTrue(result.contains("\"书名号\""));
    }

    @Test
    void testRemoveExcessWhitespace() {
        String input = "这是    多余   空格";
        String result = textCleaner.removeNoise(input);

        assertFalse(result.contains("    "));
        assertTrue(result.contains("这是 多余 空格"));
    }

    @Test
    void testFullCleaningPipeline() {
        String input = "页码：1\n\n这是内容    多余空格  'quote'  https://url.com";
        String result = textCleaner.clean(input);

        assertFalse(result.contains("页码：1"));
        assertFalse(result.contains("    "));
        assertFalse(result.contains("https://"));
        assertTrue(result.contains("这是内容"));
    }

    @Test
    void testCalculateHash() {
        String text1 = "相同内容";
        String text2 = "相同内容";
        String text3 = "不同内容";

        String hash1 = textCleaner.calculateHash(text1);
        String hash2 = textCleaner.calculateHash(text2);
        String hash3 = textCleaner.calculateHash(text3);

        assertEquals(hash1, hash2);
        assertNotEquals(hash1, hash3);
        assertEquals(32, hash1.length()); // MD5 hex length
    }

    @Test
    void testIsQualityText() {
        assertTrue(textCleaner.isQualityText("这是一段有效的文本内容，长度适中。", 10, 1000));
        assertFalse(textCleaner.isQualityText("短", 10, 1000));
        assertFalse(textCleaner.isQualityText(null, 10, 1000));
        assertFalse(textCleaner.isQualityText("        ", 5, 100)); // 空白过多
    }
}
