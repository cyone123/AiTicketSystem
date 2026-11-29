package com.smartticket.ai.parsing;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class StructuralDocumentChunker {
    private static final int TARGET = 800;
    private static final int OVERLAP = 100;

    public List<TextSegment> split(ParsedDocument document) {
        List<TextSegment> result = new ArrayList<>();
        TreeMap<Integer, String> headings = new TreeMap<>();
        List<ParsedBlock> prose = new ArrayList<>();
        var seen = new java.util.HashSet<String>();
        for (ParsedBlock block : document.blocks()) {
            // Repeated words on different pages are different sources and must remain searchable.
            if (!seen.add(block.id() + "\n" + block.text() + "\n" + block.tableRows())) { continue; }
            if (block.type().equals("heading")) {
                flush(prose, headings, document.parserVersion(), result);
                int level = block.level() == null ? 1 : block.level();
                headings.tailMap(level).clear();
                headings.put(level, block.text());
                prose.add(block);
            } else if (block.type().equals("text")) {
                if (!block.text().isBlank()) { prose.add(block); }
            } else {
                flush(prose, headings, document.parserVersion(), result);
                String prefix = prefix(headings);
                if (block.type().equals("table") && !block.tableRows().isEmpty()) {
                    for (String table : tables(block)) {
                        result.add(segment(prefix + table, List.of(block), "table", headings, document.parserVersion()));
                    }
                } else if (!block.text().isBlank()) {
                    int limit = block.type().equals("code") || block.type().equals("formula") ? 5000 : TARGET;
                    List<int[]> ranges = ranges(block.text(), limit, 0);
                    for (int i = 0; i < ranges.size(); i++) {
                        int[] range = ranges.get(i);
                        String continuation = ranges.size() > 1 ? "[续片 " + (i + 1) + "/" + ranges.size() + "]\n" : "";
                        result.add(segment(prefix + continuation + block.text().substring(range[0], range[1]),
                                List.of(block), block.type(), headings, document.parserVersion()));
                    }
                }
            }
        }
        flush(prose, headings, document.parserVersion(), result);
        if (result.isEmpty()) { throw new IllegalStateException("PDF解析后没有有效文本片段"); }
        return result;
    }

    private void flush(List<ParsedBlock> blocks, TreeMap<Integer, String> headings, String version,
                       List<TextSegment> result) {
        if (blocks.isEmpty()) { return; }
        StringBuilder text = new StringBuilder();
        List<int[]> positions = new ArrayList<>();
        for (ParsedBlock block : blocks) {
            if (!text.isEmpty()) { text.append("\n\n"); }
            int start = text.length();
            text.append(block.text());
            positions.add(new int[]{start, text.length()});
        }
        for (int[] range : ranges(text.toString(), TARGET, OVERLAP)) {
            List<ParsedBlock> sources = new ArrayList<>();
            for (int i = 0; i < blocks.size(); i++) {
                if (positions.get(i)[0] < range[1] && positions.get(i)[1] > range[0]) { sources.add(blocks.get(i)); }
            }
            result.add(segment(prefix(headings) + text.substring(range[0], range[1]), sources, "text", headings, version));
        }
        blocks.clear();
    }

    private List<int[]> ranges(String text, int limit, int overlap) {
        List<int[]> ranges = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + limit);
            if (end < text.length()) {
                for (String separator : List.of("\n\n", "\n", "。", "！", "？", "；", "，", ".", " ")) {
                    int boundary = text.lastIndexOf(separator, end - separator.length());
                    if (boundary >= start + limit / 2) { end = boundary + separator.length(); break; }
                }
                if (end > start && Character.isHighSurrogate(text.charAt(end - 1))) { end--; }
            }
            if (!text.substring(start, end).isBlank()) { ranges.add(new int[]{start, end}); }
            if (end == text.length()) { break; }
            int next = Math.max(start + 1, end - overlap);
            if (next < text.length() && Character.isLowSurrogate(text.charAt(next))) { next++; }
            start = next;
        }
        return ranges;
    }

    private List<String> tables(ParsedBlock block) {
        List<List<String>> rows = block.tableRows();
        List<String> headers = rows.getFirst();
        String header = row(headers);
        String caption = block.text().isBlank() ? "" : block.text() + "\n";
        String base = caption + header + "\n";
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder(base);
        boolean data = false;
        if (rows.size() == 1) { return List.of(base); }
        for (int rowNumber = 1; rowNumber < rows.size(); rowNumber++) {
            List<String> cells = rows.get(rowNumber);
            String row = row(cells);
            if (base.length() + row.length() > TARGET) {
                if (data) { chunks.add(current.toString()); current = new StringBuilder(base); data = false; }
                String rowContext = base + "[行 " + rowNumber + "]\n";
                if (!cells.isEmpty() && !headers.isEmpty() && cells.getFirst().length() <= 200) {
                    rowContext += headers.getFirst() + ": " + cells.getFirst() + "\n";
                }
                // Label every cell, including cells beyond the explicit header width.
                for (int i = 0; i < cells.size(); i++) {
                    String label = i < headers.size() ? headers.get(i) : "列" + (i + 1);
                    String cell = cells.get(i);
                    if (cell.isEmpty()) { chunks.add(rowContext + label + ": "); }
                    for (int[] range : ranges(cell, Math.max(100, TARGET - rowContext.length() - label.length() - 10), 0)) {
                        chunks.add(rowContext + label + ": " + cell.substring(range[0], range[1]));
                    }
                }
            } else {
                if (data && current.length() + row.length() + 1 > TARGET) {
                    chunks.add(current.toString()); current = new StringBuilder(base);
                }
                current.append(row).append('\n');
                data = true;
            }
        }
        if (data) { chunks.add(current.toString()); }
        return chunks;
    }

    private String row(List<String> cells) { return "| " + String.join(" | ", cells) + " |"; }

    private String prefix(TreeMap<Integer, String> headings) {
        return headings.isEmpty() ? "" : String.join(" > ", headings.values()) + "\n\n";
    }

    private TextSegment segment(String text, List<ParsedBlock> blocks, String type,
                                TreeMap<Integer, String> headings, String version) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("heading_path", String.join(" > ", headings.values()));
        metadata.put("content_type", type);
        metadata.put("parser_version", version);
        metadata.put("source_block_ids", String.join(",", blocks.stream().map(ParsedBlock::id).distinct().toList()));
        List<Integer> pages = blocks.stream().map(ParsedBlock::page).filter(java.util.Objects::nonNull).toList();
        if (!pages.isEmpty()) {
            metadata.put("page_start", pages.stream().min(Integer::compareTo).orElseThrow().toString());
            metadata.put("page_end", pages.stream().max(Integer::compareTo).orElseThrow().toString());
        }
        var assets = new LinkedHashSet<String>();
        blocks.forEach(b -> assets.addAll(b.assets()));
        metadata.put("asset_refs", String.join("\n", assets));
        return TextSegment.from(text, Metadata.from(metadata));
    }
}
