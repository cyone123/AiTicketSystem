package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.MineruProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/** MinerU 4.1 Tasks protocol. No automatic POST retries or automatic redirects. */
@Component
public class MineruTasksClient {
    private final MineruProperties properties;
    private final ObjectMapper json;
    private final HttpClient client;

    public MineruTasksClient(MineruProperties properties, ObjectMapper json) {
        this.properties = properties;
        this.json = json;
        client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public JsonNode create(Path file, String hash) throws IOException, InterruptedException {
        Map<String, Object> body = Map.of(
                "files", java.util.List.of(Map.of("file_name", file.getFileName().toString(),
                        "bytes", Files.size(file), "sha256sum", hash)),
                "tier", properties.getTier(), "ocr_mode", properties.getOcrMode(),
                "page_range", properties.getPageRange(), "output_formats", java.util.List.of("default"));
        return readJson(send(api("v1/tasks"), "POST", Map.of("Content-Type", "application/json"),
                HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)), HttpResponse.BodyHandlers.ofByteArray()));
    }

    public JsonNode query(String taskId) throws IOException, InterruptedException {
        String encoded = URLEncoder.encode(taskId, StandardCharsets.UTF_8).replace("+", "%20");
        return readJson(send(api("v1/tasks/" + encoded), "GET", Map.of(), HttpRequest.BodyPublishers.noBody(), HttpResponse.BodyHandlers.ofByteArray()));
    }

    public void upload(JsonNode action, Path file) throws IOException, InterruptedException {
        var headers = new java.util.LinkedHashMap<String, String>();
        action.path("headers").fields().forEachRemaining(e -> headers.put(e.getKey(), e.getValue().asText()));
        send(URI.create(action.required("url").asText()), "PUT", headers,
                HttpRequest.BodyPublishers.ofFile(file), HttpResponse.BodyHandlers.discarding());
    }

    public void download(String url, Path target) throws IOException, InterruptedException {
        send(URI.create(url), "GET", Map.of(), HttpRequest.BodyPublishers.noBody(),
                HttpResponse.BodyHandlers.ofFile(target, java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING));
    }

    private URI api(String path) {
        String base = properties.getBaseUrl().replaceAll("/+$", "");
        if (base.isBlank()) {
            throw new IllegalStateException("MinerU base-url is required when enabled");
        }
        return URI.create(base + "/" + path);
    }

    private <T> HttpResponse<T> send(URI uri, String method, Map<String, String> headers,
                                     HttpRequest.BodyPublisher body, HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
        URI base = api("");
        for (int redirect = 0; redirect <= 5; redirect++) {
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getUserInfo() != null) {
                throw new IOException("MinerU returned an unsupported transfer URL");
            }
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(properties.getRequestTimeoutMs())).method(method, body);
            boolean sameOrigin = sameOrigin(base, uri);
            for (var h : headers.entrySet()) {
                if (!h.getKey().equalsIgnoreCase("Authorization") || sameOrigin) {
                    request.header(h.getKey(), h.getValue());
                }
            }
            if (sameOrigin && !properties.getApiKey().isBlank()
                    && headers.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Authorization"))) {
                request.header("Authorization", "Bearer " + properties.getApiKey());
            }
            HttpResponse<T> response;
            var pending = client.sendAsync(request.build(), handler);
            try {
                // Bound the entire transfer, including the body after headers have arrived.
                response = pending.get(properties.getRequestTimeoutMs(), java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                pending.cancel(true);
                throw e;
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                pending.cancel(true);
                // Do not expose signed URLs, headers or response bodies in ingestion error snapshots/logs.
                throw new IOException("MinerU " + method + " transport failed");
            }
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return response;
            }
            if ((status == 301 || status == 302 || status == 303 || status == 307 || status == 308)
                    && method.equals("GET")) {
                uri = uri.resolve(response.headers().firstValue("Location")
                        .orElseThrow(() -> new IOException("MinerU redirect missing Location")));
                continue;
            }
            throw new HttpFailure(status);
        }
        throw new IOException("MinerU redirect limit exceeded");
    }

    private JsonNode readJson(HttpResponse<byte[]> response) throws IOException {
        try {
            JsonNode result = json.readTree(response.body());
            if (result == null) { throw new IOException("Empty JSON"); }
            return result;
        } catch (IOException e) {
            throw new IOException("MinerU returned invalid JSON");
        }
    }

    static boolean sameOrigin(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme())
                && java.util.Objects.equals(a.getHost(), b.getHost()) && port(a) == port(b);
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : "https".equals(uri.getScheme()) ? 443 : 80;
    }

    public static class HttpFailure extends IOException {
        private final int status;
        public HttpFailure(int status) {
            super("MinerU HTTP " + status);
            this.status = status;
        }
        public int status() { return status; }
    }
}
