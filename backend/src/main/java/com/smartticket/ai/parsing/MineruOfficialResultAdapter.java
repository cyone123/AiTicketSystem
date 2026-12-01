package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Official API v4 ZIP: full.md + *_content_list.json + images, not self-hosted Middle JSON v2. */
public class MineruOfficialResultAdapter {
    private final ObjectMapper json;

    public MineruOfficialResultAdapter(ObjectMapper json) { this.json = json; }

    public ParsedDocument read(Path directory, String modelVersion) throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        List<Path> files;
        try (var paths = Files.walk(root)) { files = paths.filter(Files::isRegularFile).toList(); }
        List<Path> lists = files.stream().filter(p -> p.getFileName().toString().equals("content_list.json")
                || p.getFileName().toString().endsWith("_content_list.json")).toList();
        if (lists.size() != 1 || files.stream().noneMatch(p -> p.getFileName().toString().equals("full.md"))) {
            throw new IOException("MinerU official ZIP requires full.md and one content_list JSON");
        }
        Path contentFile = lists.getFirst();
        JsonNode entries;
        try { entries = json.readTree(contentFile.toFile()); }
        catch (IOException e) { throw new IOException("MinerU official content_list contains invalid JSON"); }
        if (entries == null || !entries.isArray()) { throw new IOException("Unsupported MinerU official content_list format"); }
        List<ParsedBlock> blocks = new ArrayList<>();
        int ordinal = 0;
        for (JsonNode entry : entries) {
            String type = entry.path("type").asText();
            Integer page = entry.hasNonNull("page_idx") ? entry.get("page_idx").intValue() + 1 : null;
            String id = "p" + (page == null ? "unknown" : page) + "-b" + ordinal++;
            if (List.of("header", "footer", "page_number", "discarded").contains(type)) { continue; }
            List<String> assets = new ArrayList<>();
            if (entry.hasNonNull("img_path") && !entry.get("img_path").asText().isBlank()) {
                assets.add(asset(root, contentFile, entry.get("img_path").asText()));
            }
            Integer level = null;
            String text;
            List<List<String>> rows = List.of();
            switch (type) {
                case "text" -> {
                    text = entry.path("text").asText();
                    if (entry.hasNonNull("text_level")) { type = "heading"; level = entry.get("text_level").intValue(); }
                }
                case "table" -> {
                    String body = entry.path("table_body").asText();
                    text = join(entry.path("table_caption"), entry.path("table_footnote"));
                    var html = Jsoup.parseBodyFragment(body);
                    List<List<String>> table = new ArrayList<>();
                    for (var row : html.select("tr")) {
                        List<String> cells = row.select("th, td").stream().map(c -> c.wholeText()).toList();
                        if (!cells.isEmpty()) { table.add(cells); }
                    }
                    rows = table;
                    if (table.isEmpty()) { text = text + "\n" + html.wholeText(); }
                    for (var img : html.select("img[src]")) { assets.add(asset(root, contentFile, img.attr("src"))); }
                }
                case "image" -> text = join(entry.path("image_caption"), entry.path("image_footnote"));
                case "equation" -> { type = "formula"; text = entry.path("text").asText(); }
                case "code" -> text = join(entry.path("code_caption"), entry.path("code_body"));
                case "list" -> { type = "text"; text = join(entry.path("list_items")); }
                default -> {
                    text = entry.path("text").asText();
                    if (text.isBlank()) { throw new IOException("Unsupported MinerU official content block type"); }
                    type = "text";
                }
            }
            blocks.add(new ParsedBlock(id, type, text, level, page, rows, assets));
        }
        // API v4 does not promise a worker version in this representation; record provider/model identity honestly.
        return new ParsedDocument("official-v4/" + modelVersion, blocks);
    }

    private String join(JsonNode... nodes) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : nodes) {
            if (node.isArray()) { node.forEach(value -> values.add(value.asText())); }
            else if (node.isTextual() && !node.asText().isBlank()) { values.add(node.asText()); }
        }
        return String.join("\n", values);
    }

    private String asset(Path root, Path contentFile, String reference) throws IOException {
        if (reference.startsWith("https://") || reference.startsWith("http://")) { return reference; }
        Path file = contentFile.getParent().resolve(reference.replace('\\', '/')).normalize();
        if (!file.startsWith(root)) { throw new IOException("MinerU official asset escaped artifact directory"); }
        return root.relativize(file).toString().replace('\\', '/');
    }
}
