package com.smartticket.ai.parsing;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class StructuralDocumentChunkerTest {
    private final StructuralDocumentChunker chunker = new StructuralDocumentChunker();

    @Test
    void preservesSectionsReadingOrderAndPageRanges() {
        var chunks = chunker.split(new ParsedDocument("4.1.0", List.of(
                block("h1", "heading", "制度", 1, 1), block("a", "text", "第一栏", null, 1),
                block("b", "text", "第二栏", null, 2), block("h2", "heading", "例外", 2, 2),
                block("c", "text", "短段落", null, 3))));
        assertEquals(2, chunks.size());
        assertTrue(chunks.getFirst().text().indexOf("第一栏") < chunks.getFirst().text().indexOf("第二栏"));
        assertEquals("1", chunks.getFirst().metadata().getString("page_start"));
        assertEquals("2", chunks.getFirst().metadata().getString("page_end"));
        assertEquals("制度 > 例外", chunks.getLast().metadata().getString("heading_path"));
        assertEquals("h2,c", chunks.getLast().metadata().getString("source_block_ids"));
        assertFalse(chunks.getLast().text().contains("第二栏"));
    }

    @Test
    void keepsShortBlocksAndRepeatedTextFromDifferentPages() {
        var chunks = chunker.split(new ParsedDocument("v", List.of(block("a", "text", "相同条款", null, 1),
                block("b", "text", "相同条款", null, 2),
                new ParsedBlock("t", "table", "", null, 2, List.of(List.of("名", "值"), List.of("甲", "乙")), null))));
        assertTrue(chunks.getFirst().text().contains("相同条款\n\n相同条款"));
        assertTrue(chunks.getLast().text().contains("甲"));
        assertEquals("table", chunks.getLast().metadata().getString("content_type"));
    }

    @Test
    void splitsLongTablesAndCellsWithoutDroppingContent() {
        String cell = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".repeat(90) + "末尾校验";
        var rows = new java.util.ArrayList<List<String>>();
        rows.add(List.of("项目", "说明"));
        rows.add(List.of("长条款", cell));
        for (int i = 0; i < 80; i++) { rows.add(List.of("item" + i, "value" + i)); }
        var chunks = chunker.split(new ParsedDocument("v", List.of(
                new ParsedBlock("t", "table", "政策表", null, 1, rows, null))));
        assertTrue(chunks.size() > 4);
        assertTrue(chunks.stream().allMatch(c -> c.text().contains("项目") && c.text().contains("说明")));
        String all = chunks.stream().map(c -> c.text()).collect(java.util.stream.Collectors.joining());
        assertTrue(all.contains("末尾校验"));
        assertTrue(chunks.stream().filter(c -> c.text().contains("末尾校验"))
                .allMatch(c -> c.text().contains("长条款") && c.text().contains("[行 1]")));
        for (int i = 0; i < 80; i++) { assertTrue(all.contains("value" + i)); }
        assertTrue(all.contains("长条款"));
    }

    @Test
    void preservesLinksCodeFormulasAndImageCaptions() {
        String code = "`code`\nhttps://example.com/" + "x".repeat(5100);
        var chunks = chunker.split(new ParsedDocument("v", List.of(block("c", "code", code, null, 1),
                block("f", "formula", "E=mc^2", null, 1),
                new ParsedBlock("i", "image", "网络拓扑说明", null, 2, null, List.of("images/a.png")))));
        assertTrue(chunks.getFirst().text().contains("`code`\nhttps://example.com/"));
        assertTrue(chunks.getFirst().text().contains("续片"));
        assertEquals("formula", chunks.get(2).metadata().getString("content_type"));
        assertEquals("images/a.png", chunks.getLast().metadata().getString("asset_refs"));
    }

    @Test
    void splitsTextWithOverlapButNeverAcrossSections() {
        var chunks = chunker.split(new ParsedDocument("v", List.of(block("a", "text", "甲".repeat(1600), null, 1),
                block("h", "heading", "第二章", 1, 2), block("b", "text", "乙", null, 2))));
        assertEquals(4, chunks.size());
        assertEquals(800, chunks.getFirst().text().length());
        assertEquals(200, chunks.get(2).text().length());
        assertFalse(chunks.getLast().text().contains("甲"));
    }

    @Test
    void failsEmptyOrImageOnlyDocumentWithoutInventingDescription() {
        assertThrows(IllegalStateException.class, () -> chunker.split(new ParsedDocument("v", List.of())));
        assertThrows(IllegalStateException.class, () -> chunker.split(new ParsedDocument("v", List.of(
                new ParsedBlock("i", "image", "", null, null, null, List.of("images/a.png"))))));
    }

    static ParsedBlock block(String id, String type, String text, Integer level, Integer page) {
        return new ParsedBlock(id, type, text, level, page, null, null);
    }
}
