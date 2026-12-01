package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.IngestionLeaseLostException;
import com.smartticket.properties.FileProperties;
import com.smartticket.properties.MineruProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MineruOfficialApiTest {
    @TempDir Path temp;
    final ObjectMapper json = new ObjectMapper();
    HttpServer api;
    MineruProperties properties;
    MineruOfficialClient client;
    MineruDocumentParsingService service;
    ParseJobStateStore state;
    DocumentIngestJob job;
    SourceDocument document;
    Path file;
    String base;
    AtomicInteger posts = new AtomicInteger(), puts = new AtomicInteger(), polls = new AtomicInteger(), downloads = new AtomicInteger();
    AtomicBoolean uploaded = new AtomicBoolean(), failParse = new AtomicBoolean(), taskMissing = new AtomicBoolean();
    AtomicBoolean noDataId = new AtomicBoolean(), lost = new AtomicBoolean();
    AtomicReference<String> businessError = new AtomicReference<>();
    AtomicInteger uploadStatus = new AtomicInteger(200);
    String dataId;
    final List<Saved> saved = new ArrayList<>();
    record Saved(String task, String file, String upload, Boolean uploaded, String artifact) { }

    @BeforeEach
    void setup() throws Exception {
        api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + api.getAddress().getPort();
        properties = new MineruProperties(); properties.setEnabled(true);
        properties.setProvider(MineruProperties.Provider.OFFICIAL);
        properties.setBaseUrl(base); properties.setApiKey("official-secret");
        properties.setPollIntervalMs(1); properties.setWaitTimeoutMs(5000);
        api.createContext("/api/v4/file-urls/batch", exchange -> {
            assertEquals("POST", exchange.getRequestMethod());
            assertEquals("Bearer official-secret", exchange.getRequestHeaders().getFirst("Authorization"));
            posts.incrementAndGet();
            JsonNode request = json.readTree(exchange.getRequestBody());
            assertEquals("vlm", request.path("model_version").asText());
            assertEquals("ch", request.path("language").asText());
            assertTrue(request.path("enable_table").asBoolean());
            assertTrue(request.path("enable_formula").asBoolean());
            assertFalse(request.has("tier")); assertFalse(request.has("output_formats"));
            JsonNode input = request.path("files").get(0);
            assertEquals("source.pdf", input.path("name").asText());
            assertFalse(input.path("is_ocr").asBoolean());
            assertFalse(input.has("sha256sum"));
            dataId = input.path("data_id").asText();
            if (businessError.get() != null) { respond(exchange, businessError.get()); return; }
            respond(exchange, "{\"code\":0,\"data\":{\"batch_id\":\"batch\",\"file_urls\":[\"" + uploadUrl() + "\"]}}");
        });
        api.createContext("/signed-upload", exchange -> {
            assertEquals("PUT", exchange.getRequestMethod());
            assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
            assertNull(exchange.getRequestHeaders().getFirst("Content-Type"));
            assertEquals("pdf bytes", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            // Receipt must have been fenced and saved before the first byte upload.
            assertTrue(saved.stream().anyMatch(s -> "batch".equals(s.task()) && uploadUrl().equals(s.upload())));
            puts.incrementAndGet();
            uploaded.set(uploadStatus.get() != 403);
            if (uploadStatus.get() != 200) {
                MineruParsingServiceTest.respond(exchange, uploadStatus.get(), "private signed URL");
            } else { respond(exchange, ""); }
        });
        api.createContext("/api/v4/extract-results/batch/batch", exchange -> {
            assertEquals("Bearer official-secret", exchange.getRequestHeaders().getFirst("Authorization"));
            int query = polls.incrementAndGet();
            if (taskMissing.getAndSet(false)) { respond(exchange, "{\"code\":-60012,\"msg\":\"private url\"}"); return; }
            String phase = failParse.get() ? "failed" : !uploaded.get() || query <= 2 ? "waiting-file"
                    : query == 3 ? "pending" : query == 4 ? "converting" : "done";
            String id = noDataId.get() ? "" : ",\"data_id\":\"" + dataId + "\"";
            respond(exchange, "{\"code\":0,\"data\":{\"batch_id\":\"batch\",\"extract_result\":[{\"state\":\"" + phase
                    + "\",\"file_name\":\"source.pdf\",\"full_zip_url\":\"" + base + "/result?signature=signed\"" + id + "}]}}");
        });
        api.createContext("/result", exchange -> {
            assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
            downloads.incrementAndGet();
            try {
                byte[] bytes = officialZip(); lost.set(true);
                exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
            } catch (Exception e) { throw new IOException(e); }
        });
        api.start();
        file = temp.resolve("source.pdf"); Files.writeString(file, "pdf bytes");
        FileProperties files = new FileProperties(); files.setLocation(temp.toString());
        client = new MineruOfficialClient(properties, json);
        state = mock(ParseJobStateStore.class);
        when(state.completedArtifacts(anyLong(), anyString())).thenReturn(List.of());
        doAnswer(call -> {
            DocumentIngestJob value = call.getArgument(0);
            saved.add(new Saved(value.getParseTaskId(), value.getParseFileId(), value.getParseUploadUrl(),
                    value.getParseUploadCompleted(), value.getParseArtifactPath()));
            return null;
        }).when(state).save(any());
        service = new MineruDocumentParsingService(properties,
                List.of(new MineruTasksClient(properties, json), client), state,
                new ParsingArtifactStore(properties, files), new MineruResultAdapter(json));
        job = DocumentIngestJob.builder().id(1L).documentId(2L).leaseOwner("worker").leaseToken("token").build();
        document = new SourceDocument(); document.setId(2L);
    }

    @AfterEach void stop() { api.stop(0); }

    @Test
    void officialUploadPollDownloadAndArtifactReuseWorkThroughSelectedAdapter() {
        var parsed = service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals("official-v4/vlm", parsed.parserVersion());
        assertEquals("heading", parsed.blocks().getFirst().type());
        assertEquals(2, parsed.blocks().getLast().page());
        var chunks = new StructuralDocumentChunker().split(parsed);
        assertTrue(chunks.stream().anyMatch(c -> c.text().contains("100")));
        assertTrue(chunks.stream().anyMatch(c -> c.text().contains("`a()`")));
        assertTrue(saved.stream().anyMatch(s -> Boolean.TRUE.equals(s.uploaded())));
        assertNotNull(job.getParseArtifactPath());
        assertEquals(parsed, service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertEquals(1, posts.get()); assertEquals(1, puts.get()); assertEquals(1, downloads.get());
    }

    @Test
    void resumesPersistedUploadReceiptWithoutCreatingAnotherBatch() throws Exception {
        resume(false);
        service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals(0, posts.get()); assertEquals(1, puts.get());
    }

    @Test
    void confirmedUploadIsNotRepeatedAfterRestartEvenWhileServerIsWaiting() throws Exception {
        resume(true); uploaded.set(true);
        service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals(0, posts.get()); assertEquals(0, puts.get());
    }

    @Test
    void matchesSingleFileWhenOfficialExampleOmitsDataId() throws Exception {
        resume(true); uploaded.set(true); noDataId.set(true);
        assertNotNull(service.parse(file, document, job, IngestionProgressReporter.noop()));
    }

    @Test
    void officialBusinessErrorsAndAuthEnvelopeAreSanitizedWithoutResubmission() throws Exception {
        for (String error : List.of("{\"code\":-60018,\"msg\":\"private signed URL\"}",
                "{\"success\":false,\"msgCode\":\"A0211\",\"msg\":\"official-secret\"}")) {
            businessError.set(error);
            IOException failure = assertThrows(IOException.class, () -> client.submit(file, "hash"));
            assertFalse(failure.getMessage().contains("official-secret"));
            assertFalse(failure.getMessage().contains("private"));
        }
        assertEquals(2, posts.get());
    }

    @Test
    void missingTaskRecreatesReceiptButFailedParsingDefersToBusinessRetry() throws Exception {
        resume(false); taskMissing.set(true);
        service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals(1, posts.get());
        job.setParseArtifactPath(null); failParse.set(true);
        assertThrows(IllegalStateException.class, () -> service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseTaskId()); assertNull(job.getParseUploadUrl());
        assertEquals(1, posts.get());
    }

    @Test
    void expiredUploadReceiptClearsForNextBusinessAttempt() throws Exception {
        resume(false); job.setParseStartedAt(LocalDateTime.now().minusHours(25));
        assertThrows(IllegalStateException.class, () -> service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseTaskId()); assertEquals(0, puts.get()); assertEquals(0, posts.get());
    }

    @Test
    void rejectedSignedUploadClearsReceiptWithoutRecreatingInsideAttempt() throws Exception {
        resume(false); uploadStatus.set(403);
        assertThrows(IllegalStateException.class, () -> service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseTaskId()); assertNull(job.getParseUploadUrl());
        assertEquals(0, posts.get()); assertEquals(1, puts.get());
    }

    @Test
    void uncertainUploadResponseQueriesExistingBatchBeforeSendingAnyMoreBytes() throws Exception {
        resume(false); uploadStatus.set(500);
        assertThrows(IllegalStateException.class, () -> service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertEquals("batch", job.getParseTaskId()); assertFalse(job.getParseUploadCompleted());
        assertNotNull(job.getParseUploadUrl());
        polls.set(2); uploadStatus.set(200);
        service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals(0, posts.get()); assertEquals(1, puts.get());
    }

    @Test
    void mismatchedDataIdDoesNotAcceptSomeOtherResult() throws Exception {
        resume(true); job.setParseFileId("another-file");
        assertThrows(IllegalStateException.class, () -> service.parse(file, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseArtifactPath()); assertEquals(0, posts.get()); assertEquals(0, downloads.get());
    }

    @Test
    void malformedSignedUrlDoesNotExposeItsSignatureInErrors() {
        IOException error = assertThrows(IOException.class,
                () -> client.download("http://invalid host/?signature=private-secret", temp.resolve("partial")));
        assertFalse(error.getMessage().contains("private-secret"));
    }

    @Test
    void leaseLostDuringDownloadCannotPublishOfficialArtifact() {
        IngestionProgressReporter reporter = new IngestionProgressReporter() {
            public void report(String phase, int current, int total) { assertOwned(); }
            public void assertOwned() { if (lost.get()) { throw new IngestionLeaseLostException(job.getId()); } }
        };
        assertThrows(IngestionLeaseLostException.class, () -> service.parse(file, document, job, reporter));
        assertNull(job.getParseArtifactPath());
        assertTrue(saved.stream().noneMatch(s -> s.artifact() != null));
    }

    @Test
    void providerAndOfficialOptionsArePartOfFingerprintButCredentialsAreNot() throws Exception {
        String first = fingerprint();
        properties.setApiKey("rotated"); assertEquals(first, fingerprint());
        properties.getOfficial().setLanguage("en"); assertNotEquals(first, fingerprint());
        properties.getOfficial().setLanguage("ch");
        properties.setProvider(MineruProperties.Provider.SELF_HOSTED); assertNotEquals(first, fingerprint());
        String oldConfig = String.join("\n", "middle-2.0-adapter-1", hash(), properties.getBaseUrl(),
                properties.getServiceVersion(), properties.getTier(), properties.getOcrMode(), properties.getPageRange());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(oldConfig.getBytes(StandardCharsets.UTF_8))), fingerprint());
    }

    @Test
    void switchingProviderDoesNotResumeSelfHostedReceipt() throws Exception {
        properties.setProvider(MineruProperties.Provider.SELF_HOSTED);
        job.setParseFingerprint(fingerprint()); job.setParseTaskId("self-hosted-task"); job.setParseFileId("self-hosted-file");
        properties.setProvider(MineruProperties.Provider.OFFICIAL);
        service.parse(file, document, job, IngestionProgressReporter.noop());
        assertEquals(1, posts.get());
        assertEquals("batch", job.getParseTaskId());
    }

    void resume(boolean completed) throws Exception {
        dataId = "saved-data-id";
        job.setParseFingerprint(fingerprint()); job.setParseTaskId("batch"); job.setParseFileId(dataId);
        job.setParseUploadUrl(uploadUrl()); job.setParseUploadCompleted(completed); job.setParseStartedAt(LocalDateTime.now());
        saved.add(new Saved("batch", dataId, uploadUrl(), completed, null));
    }

    String fingerprint() throws Exception { return service.fingerprint(hash()); }
    String hash() throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))); }
    String uploadUrl() { return base + "/signed-upload?signature=signed"; }

    static void respond(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        if (body.isEmpty()) { exchange.sendResponseHeaders(200, -1); exchange.close(); }
        else { MineruParsingServiceTest.respond(exchange, 200, body); }
    }

    static byte[] officialZip() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            MineruTestPackage.add(zip, "full.md", "# Policy".getBytes(StandardCharsets.UTF_8));
            MineruTestPackage.add(zip, "source_content_list.json", CONTENT.getBytes(StandardCharsets.UTF_8));
            MineruTestPackage.add(zip, "images/a.png", new byte[]{1, 2});
        }
        return bytes.toByteArray();
    }

    static final String CONTENT = """
        [{"type":"text","text":"Policy","text_level":1,"page_idx":0},
         {"type":"text","text":"See [link](https://example.com) and `a()`.","page_idx":0},
         {"type":"table","table_caption":["Limits"],"table_footnote":["Annual"],"page_idx":0,
          "table_body":"<table><tr><th>Role</th><th>Limit</th></tr><tr><td>Staff</td><td>100</td></tr></table>"},
         {"type":"equation","text":"E=mc^2","page_idx":1},
         {"type":"code","code_body":"print('ok')","code_caption":["Example"],"page_idx":1},
         {"type":"list","list_items":["One","Two"],"page_idx":1},
         {"type":"image","img_path":"images/a.png","image_caption":["Architecture"],"image_footnote":[],"page_idx":1}]
        """;
}
