package com.smartticket.ai.parsing;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class MineruTestPackage {
    static final String MIDDLE = """
        {"schema":"docvortex.middle","schema_version":"2.0","is_full_document":true,
         "metadata":{"file_suffix":"pdf","producer":{"name":"mineru","version":"4.1.0"}},
         "pages":[{"page_idx":0,"blocks":[
           {"type":"doc_title","level":1,"index":0,"content":[{"type":"text","content":"企业制度"}]},
           {"type":"text","index":1,"content":[{"type":"text","content":"查看"},
             {"type":"hyperlink","url":"https://example.com","content":[{"type":"text","content":"链接"}]},
             {"type":"code_inline","content":"a()"},{"type":"equation_inline","content":"x+y"}]},
           {"type":"table","index":2,"content":[
             {"type":"table_caption","content":[{"type":"text","content":"配额"}]},
             {"type":"table_body","content":"<table><tr><th>类型</th><th>额度</th></tr><tr><td>员工</td><td>100</td></tr></table>"}]},
           {"type":"image","index":3,"content":[
             {"type":"image_body","image_path":"images/a.png","content":"已有图像说明"}]}]}]}
        """;

    static byte[] zip() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            add(zip, "middle_json.json", MIDDLE.getBytes(StandardCharsets.UTF_8));
            add(zip, "structured_content.json", "{\"pages\":[]}".getBytes(StandardCharsets.UTF_8));
            add(zip, "markdown.md", "# 企业制度".getBytes(StandardCharsets.UTF_8));
            add(zip, "images/a.png", new byte[]{1, 2, 3});
        }
        return bytes.toByteArray();
    }

    static void add(ZipOutputStream zip, String name, byte[] data) throws Exception {
        zip.putNextEntry(new ZipEntry(name)); zip.write(data); zip.closeEntry();
    }
}
