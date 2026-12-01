package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MineruOfficialResultAdapterTest {
    @TempDir Path root;
    final ObjectMapper json = new ObjectMapper();
    final MineruResultAdapter adapter = new MineruResultAdapter(json);

    @Test
    void normalizesDocumentedContentListTypesWithoutFlatteningTables() throws Exception {
        packageFiles(root, MineruOfficialApiTest.CONTENT);
        var result = adapter.readOfficial(root, "pipeline");
        assertEquals("official-v4/pipeline", result.parserVersion());
        assertEquals("heading", result.blocks().getFirst().type());
        assertEquals(1, result.blocks().getFirst().level());
        assertEquals("Limits\nAnnual", result.blocks().get(2).text());
        assertEquals(java.util.List.of("Staff", "100"), result.blocks().get(2).tableRows().get(1));
        assertEquals("formula", result.blocks().get(3).type());
        assertEquals("Example\nprint('ok')", result.blocks().get(4).text());
        assertEquals("One\nTwo", result.blocks().get(5).text());
        assertEquals("p2-b6", result.blocks().getLast().id());
        adapter.validateAssets(root, result);
    }

    @Test
    void nestedOfficialPackagesKeepCorrectRelativeAssetPaths() throws Exception {
        Path nested = root.resolve("source"); packageFiles(nested, MineruOfficialApiTest.CONTENT);
        var result = adapter.readOfficial(root, "vlm");
        assertEquals("source/images/a.png", result.blocks().getLast().assets().getFirst());
        adapter.validateAssets(root, result);
    }

    @Test
    void unknownPageStaysUnknownAndDuplicateTextOnDifferentPagesRetainsItsIdentity() throws Exception {
        packageFiles(root, """
            [{"type":"text","text":"Same","page_idx":0},
             {"type":"text","text":"Same","page_idx":1},
             {"type":"text","text":"No page"}]
            """);
        var result = adapter.readOfficial(root, "vlm");
        assertNull(result.blocks().getLast().page());
        assertNotEquals(result.blocks().getFirst().id(), result.blocks().get(1).id());
        assertEquals(2, result.blocks().get(1).page());
    }

    @Test
    void missingOrEscapingAssetsFailValidation() throws Exception {
        packageFiles(root, MineruOfficialApiTest.CONTENT);
        Files.delete(root.resolve("images/a.png"));
        var result = adapter.readOfficial(root, "vlm");
        assertThrows(IOException.class, () -> adapter.validateAssets(root, result));
        Files.writeString(root.resolve("source_content_list.json"),
                "[{\"type\":\"image\",\"img_path\":\"../outside.png\"}]");
        assertThrows(IOException.class, () -> adapter.readOfficial(root, "vlm"));
    }

    @Test
    void unsupportedPackagesFailWithoutMarkdownFallback() throws Exception {
        packageFiles(root, "{\"pages\":[]}");
        assertThrows(IOException.class, () -> adapter.readOfficial(root, "vlm"));
        Files.writeString(root.resolve("source_content_list.json"), "[{\"type\":\"future-unknown-type\"}]");
        assertThrows(IOException.class, () -> adapter.readOfficial(root, "vlm"));
        Files.delete(root.resolve("source_content_list.json"));
        assertThrows(IOException.class, () -> adapter.readOfficial(root, "vlm"));
    }

    @Test
    void ambiguousContentListsAreRejected() throws Exception {
        packageFiles(root, MineruOfficialApiTest.CONTENT);
        Files.writeString(root.resolve("other_content_list.json"), MineruOfficialApiTest.CONTENT);
        assertThrows(IOException.class, () -> adapter.readOfficial(root, "vlm"));
    }

    private void packageFiles(Path directory, String content) throws IOException {
        Files.createDirectories(directory.resolve("images"));
        Files.writeString(directory.resolve("full.md"), "# Original markdown retained");
        Files.writeString(directory.resolve("source_content_list.json"), content);
        Files.write(directory.resolve("images/a.png"), new byte[]{1, 2});
    }
}
