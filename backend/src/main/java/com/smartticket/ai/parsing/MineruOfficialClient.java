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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Official precision API v4: one local PDF per batch, signed PUT, batch polling. */
@Component
public class MineruOfficialClient extends MineruHttpTransport implements MineruRemoteClient {
    public MineruOfficialClient(MineruProperties properties, ObjectMapper json) {
        super(properties, json, properties.effectiveBaseUrl());
    }

    @Override
    public MineruProperties.Provider provider() { return MineruProperties.Provider.OFFICIAL; }

    @Override
    public Receipt submit(Path file, String hash) throws IOException, InterruptedException {
        if (Files.size(file) > 200L * 1024 * 1024) { throw new IOException("MinerU official PDF exceeds the 200 MB limit"); }
        String dataId = UUID.randomUUID().toString();
        var options = properties.getOfficial();
        var body = new LinkedHashMap<String, Object>();
        body.put("files", List.of(Map.of("name", file.getFileName().toString(), "data_id", dataId, "is_ocr", options.isOcr())));
        body.put("model_version", options.getModelVersion());
        body.put("language", options.getLanguage());
        body.put("enable_formula", options.isEnableFormula());
        body.put("enable_table", options.isEnableTable());
        JsonNode data = request("POST", "api/v4/file-urls/batch", body);
        return new Receipt(data.required("batch_id").asText(), dataId,
                new Upload(data.required("file_urls").required(0).asText(), Map.of()));
    }

    @Override
    public FileState poll(String taskId, String fileId) throws IOException, InterruptedException {
        String encoded = URLEncoder.encode(taskId, StandardCharsets.UTF_8).replace("+", "%20");
        JsonNode data = request("GET", "api/v4/extract-results/batch/" + encoded, null);
        JsonNode entries = data.required("extract_result");
        JsonNode selected = null;
        for (JsonNode entry : entries) {
            if (fileId.equals(entry.path("data_id").asText())) { selected = entry; break; }
        }
        // Official examples omit data_id; this adapter submits exactly one file per batch.
        if (selected == null && entries.size() == 1 && !entries.get(0).hasNonNull("data_id")) {
            selected = entries.get(0);
        }
        if (selected == null) { throw new IOException("MinerU official batch is missing the recorded file"); }
        String status = switch (selected.required("state").asText()) {
            case "done" -> "completed";
            case "waiting-file" -> "waiting-file";
            case "pending" -> "pending";
            case "running", "converting" -> "running";
            case "failed" -> "failed";
            default -> throw new IOException("Unknown MinerU official file state");
        };
        return new FileState(status, null, selected.path("full_zip_url").asText(null));
    }

    @Override
    public void upload(Upload action, Path file) throws IOException, InterruptedException {
        // Official signed PUT URLs must not carry Content-Type or the API bearer token.
        put(new Upload(action.url(), Map.of()), file, false);
    }

    @Override
    public void download(String url, Path target) throws IOException, InterruptedException { getFile(url, target, false); }

    private JsonNode request(String method, String path, Object body) throws IOException, InterruptedException {
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body));
        JsonNode result = readJson(send(api(path), method, Map.of("Content-Type", "application/json"), publisher,
                HttpResponse.BodyHandlers.ofByteArray(), true));
        // Authentication failures can use msgCode rather than the numeric business code envelope.
        if (!result.path("code").isIntegralNumber() || result.path("code").asInt() != 0) {
            String code = result.hasNonNull("msgCode") ? result.path("msgCode").asText() : result.path("code").asText("unknown");
            if (code.equals("-60012")) { throw new HttpFailure(404); }
            // Do not copy server msg/err_msg: these can contain signed URLs or credentials.
            String safeCode = code.matches("[A-Za-z0-9_-]{1,32}") ? code : "unknown";
            throw new IOException("MinerU official API error (code=" + safeCode + ")");
        }
        return result.required("data");
    }
}
