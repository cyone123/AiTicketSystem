package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reads the versioned Middle JSON, not rendered Markdown or historical content_list formats. */
@Component
public class MineruResultAdapter {
    private final ObjectMapper json;

    public MineruResultAdapter(ObjectMapper json) { this.json = json; }

    public ParsedDocument readOfficial(Path directory, String modelVersion) throws IOException {
        return new MineruOfficialResultAdapter(json).read(directory, modelVersion);
    }

    public ParsedDocument read(Path directory) throws IOException {
        JsonNode root = json.readTree(directory.resolve("middle_json.json").toFile());
        if (!root.path("schema").asText().equals("docvortex.middle")
                || !root.path("schema_version").asText().equals("2.0")
                || !root.path("pages").isArray() || !root.path("is_full_document").asBoolean()) {
            throw new IOException("Unsupported or incomplete MinerU Middle JSON contract");
        }
        // Both representations are retained, but the versioned representation defines block identity.
        if (!Files.isRegularFile(directory.resolve("markdown.md"))
                || !json.readTree(directory.resolve("structured_content.json").toFile()).path("pages").isArray()) {
            throw new IOException("MinerU default artifact package is incomplete");
        }
        List<ParsedBlock> blocks = new ArrayList<>();
        for (JsonNode page : root.path("pages")) {
            Integer pageNumber = page.hasNonNull("page_idx") ? page.get("page_idx").intValue() + 1 : null;
            int ordinal = 0;
            for (JsonNode block : page.path("blocks")) {
                String id = "p" + (pageNumber == null ? "unknown" : pageNumber) + "-b"
                        + block.path("index").asText(Integer.toString(ordinal++));
                append(block, id, pageNumber, blocks);
            }
        }
        return new ParsedDocument(root.path("metadata").path("producer").path("version").asText("unknown"), blocks);
    }

    private void append(JsonNode block, String id, Integer page, List<ParsedBlock> result) throws IOException {
        String type = block.path("type").asText();
        if (List.of("header", "footer", "page_number").contains(type)) { return; }
        if (type.equals("list") || type.equals("index")) {
            int i = 0;
            for (JsonNode child : block.path("content")) { append(child, id + "-" + i++, page, result); }
            return;
        }
        if (type.equals("doc_title") || type.equals("paragraph_title")) {
            result.add(new ParsedBlock(id, "heading", inline(block.path("content")),
                    block.hasNonNull("level") ? block.get("level").intValue() : null, page, null, null));
            return;
        }
        if (List.of("table", "image", "chart", "code").contains(type)) {
            List<String> text = new ArrayList<>();
            List<List<String>> rows = new ArrayList<>();
            List<String> assets = new ArrayList<>();
            for (JsonNode child : block.path("content")) {
                String childType = child.path("type").asText();
                String content = inline(child.path("content"));
                collectAssets(child, assets);
                if (childType.equals("table_body") && content.stripLeading().startsWith("<")) {
                    var html = Jsoup.parseBodyFragment(content);
                    for (var row : html.select("tr")) {
                        List<String> cells = new ArrayList<>();
                        for (var cell : row.select("th, td")) { cells.add(cell.wholeText()); }
                        if (!cells.isEmpty()) { rows.add(cells); }
                    }
                    if (rows.isEmpty() && !html.text().isBlank()) { text.add(html.text()); }
                } else if (!content.isBlank()) {
                    text.add(content);
                }
            }
            result.add(new ParsedBlock(id, type, String.join("\n", text), null, page, rows, assets));
            return;
        }
        String text = inline(block.path("content"));
        List<String> assets = new ArrayList<>();
        collectAssets(block, assets);
        // Unknown textual leaf types remain searchable instead of being silently dropped.
        result.add(new ParsedBlock(id, type.equals("equation") ? "formula" : "text", text, null, page, null, assets));
    }

    private String inline(JsonNode node) {
        if (node.isTextual()) { return node.textValue(); }
        if (node.isArray()) {
            StringBuilder out = new StringBuilder();
            for (JsonNode item : node) { out.append(inline(item)); }
            return out.toString();
        }
        if (node.isObject()) {
            String value = inline(node.path("content"));
            return switch (node.path("type").asText()) {
                case "hyperlink" -> "[" + value + "](" + node.path("url").asText() + ")";
                case "code_inline" -> "`" + value + "`";
                case "equation_inline" -> "$" + value + "$";
                default -> value;
            };
        }
        return "";
    }

    private void collectAssets(JsonNode block, List<String> assets) throws IOException {
        if (block.hasNonNull("image_path")) {
            String asset = block.get("image_path").asText();
            if (!asset.isBlank()) { assets.add(asset); }
        }
        // HTML bodies may reference materialized table/chart/image crops.
        if (block.path("content").isTextual()) {
            for (var img : Jsoup.parseBodyFragment(block.get("content").asText()).select("img[src]")) {
                assets.add(img.attr("src"));
            }
        }
    }

    public void validateAssets(Path directory, ParsedDocument document) throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        for (ParsedBlock block : document.blocks()) {
            for (String asset : block.assets()) {
                if (asset.startsWith("https://") || asset.startsWith("http://")) { continue; }
                Path file = root.resolve(asset).normalize();
                if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                    throw new IOException("MinerU artifact references a missing or invalid asset");
                }
            }
        }
    }
}
