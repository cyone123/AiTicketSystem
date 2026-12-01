package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.properties.MineruProperties;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/** Shared bounded transport; credentials are never forwarded to a different origin. */
public class MineruHttpTransport {
    protected final MineruProperties properties;
    protected final ObjectMapper json;
    private final String baseUrl;
    private final HttpClient client;

    public MineruHttpTransport(MineruProperties properties, ObjectMapper json, String baseUrl) {
        this.properties = properties;
        this.json = json;
        this.baseUrl = baseUrl;
        client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    protected void put(MineruRemoteClient.Upload action, Path file, boolean authenticate) throws IOException, InterruptedException {
        send(transferUri(action.url()), "PUT", action.headers(), HttpRequest.BodyPublishers.ofFile(file),
                HttpResponse.BodyHandlers.discarding(), authenticate);
    }

    protected void getFile(String url, Path target, boolean authenticate) throws IOException, InterruptedException {
        send(transferUri(url), "GET", Map.of(), HttpRequest.BodyPublishers.noBody(),
                HttpResponse.BodyHandlers.ofFile(target, java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING), authenticate);
    }

    protected URI api(String path) {
        String base = baseUrl.replaceAll("/+$", "");
        if (base.isBlank()) {
            throw new IllegalStateException("MinerU base-url is required when enabled");
        }
        return URI.create(base + "/" + path);
    }

    private URI transferUri(String url) throws IOException {
        try { return URI.create(url); }
        catch (IllegalArgumentException | NullPointerException e) {
            throw new IOException("MinerU returned an invalid transfer URL");
        }
    }

    protected <T> HttpResponse<T> send(URI uri, String method, Map<String, String> headers,
                                     HttpRequest.BodyPublisher body, HttpResponse.BodyHandler<T> handler, boolean authenticate) throws IOException, InterruptedException {
        URI base = api("");
        for (int redirect = 0; redirect <= 5; redirect++) {
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IOException("MinerU returned an unsupported transfer URL");
            }
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(properties.getRequestTimeoutMs())).method(method, body);
            boolean sameOrigin = sameOrigin(base, uri);
            for (var h : headers.entrySet()) {
                if (!h.getKey().equalsIgnoreCase("Authorization") || (authenticate && sameOrigin)) {
                    request.header(h.getKey(), h.getValue());
                }
            }
            if (authenticate && sameOrigin && !properties.getApiKey().isBlank()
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
                String location = response.headers().firstValue("Location")
                        .orElseThrow(() -> new IOException("MinerU redirect missing Location"));
                try { uri = uri.resolve(location); }
                catch (IllegalArgumentException e) { throw new IOException("MinerU returned an invalid redirect URL"); }
                continue;
            }
            throw new HttpFailure(status);
        }
        throw new IOException("MinerU redirect limit exceeded");
    }

    protected JsonNode readJson(HttpResponse<byte[]> response) throws IOException {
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
