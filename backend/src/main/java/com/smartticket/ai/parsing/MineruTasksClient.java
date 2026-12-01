package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.MineruProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** MinerU self-hosted 4.1 Tasks protocol. */
@Component
public class MineruTasksClient extends MineruHttpTransport implements MineruRemoteClient {
    public MineruTasksClient(MineruProperties properties, ObjectMapper json) {
        super(properties, json, properties.getBaseUrl());
    }

    public JsonNode create(Path file, String hash) throws IOException, InterruptedException {
        Map<String, Object> body = Map.of(
                "files", java.util.List.of(Map.of("file_name", file.getFileName().toString(),
                        "bytes", Files.size(file), "sha256sum", hash)),
                "tier", properties.getTier(), "ocr_mode", properties.getOcrMode(),
                "page_range", properties.getPageRange(), "output_formats", java.util.List.of("default"));
        return readJson(send(api("v1/tasks"), "POST", Map.of("Content-Type", "application/json"),
                HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)), HttpResponse.BodyHandlers.ofByteArray(), true));
    }

    public JsonNode query(String taskId) throws IOException, InterruptedException {
        String encoded = URLEncoder.encode(taskId, StandardCharsets.UTF_8).replace("+", "%20");
        return readJson(send(api("v1/tasks/" + encoded), "GET", Map.of(), HttpRequest.BodyPublishers.noBody(), HttpResponse.BodyHandlers.ofByteArray(), true));
    }

    public void upload(JsonNode action, Path file) throws IOException, InterruptedException {
        upload(uploadAction(action), file);
    }

    @Override
    public void upload(Upload action, Path file) throws IOException, InterruptedException { put(action, file, true); }

    @Override
    public void download(String url, Path target) throws IOException, InterruptedException { getFile(url, target, true); }

    @Override
    public MineruProperties.Provider provider() { return MineruProperties.Provider.SELF_HOSTED; }

    @Override
    public Receipt submit(Path file, String hash) throws IOException, InterruptedException {
        JsonNode receipt = create(file, hash);
        JsonNode remote = receipt.required("files").required(0);
        return new Receipt(receipt.required("task_id").asText(), remote.required("file_id").asText(),
                remote.hasNonNull("upload") ? uploadAction(remote.get("upload")) : null);
    }

    @Override
    public FileState poll(String taskId, String fileId) throws IOException, InterruptedException {
        for (JsonNode file : query(taskId).path("files")) {
            if (fileId.equals(file.path("file_id").asText())) {
                return new FileState(file.required("status").asText(),
                        file.hasNonNull("upload") ? uploadAction(file.get("upload")) : null,
                        file.path("result_url").asText(null));
            }
        }
        throw new IOException("MinerU task response is missing the recorded file ID");
    }

    private Upload uploadAction(JsonNode action) {
        var headers = new java.util.LinkedHashMap<String, String>();
        action.path("headers").fields().forEachRemaining(e -> headers.put(e.getKey(), e.getValue().asText()));
        return new Upload(action.required("url").asText(), headers);
    }
}
