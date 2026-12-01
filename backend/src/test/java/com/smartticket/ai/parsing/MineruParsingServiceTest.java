package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.IngestionLeaseLostException;
import com.smartticket.properties.FileProperties;
import com.smartticket.properties.MineruProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MineruParsingServiceTest {
    @TempDir Path temp;
    HttpServer server;
    final ObjectMapper json = new ObjectMapper();
    MineruProperties properties;
    ParseJobStateStore state;
    ParsingArtifactStore artifacts;
    MineruDocumentParsingService service;
    Path pdf;
    DocumentIngestJob job;
    SourceDocument document;
    AtomicInteger posts = new AtomicInteger();
    AtomicInteger puts = new AtomicInteger();
    AtomicInteger queries = new AtomicInteger();
    AtomicBoolean uploaded = new AtomicBoolean();
    AtomicBoolean remoteFailed = new AtomicBoolean();
    AtomicBoolean expired = new AtomicBoolean();
    AtomicBoolean leaseLost = new AtomicBoolean();
    AtomicBoolean brokenPackage = new AtomicBoolean();

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        properties = new MineruProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/parser");
        properties.setApiKey("test-secret");
        properties.setEnabled(true);
        properties.setPollIntervalMs(1);
        properties.setWaitTimeoutMs(5000);
        server.createContext("/parser/v1/tasks", e -> {
            assertEquals("Bearer test-secret", e.getRequestHeaders().getFirst("Authorization"));
            if (e.getRequestMethod().equals("POST")) {
                posts.incrementAndGet();
                var request = json.readTree(e.getRequestBody());
                assertEquals("standard", request.path("tier").asText());
                assertEquals("auto", request.path("ocr_mode").asText());
                assertEquals(64, request.path("files").get(0).path("sha256sum").asText().length());
                assertFalse(request.path("files").get(0).has("file_id"));
                respond(e, 202, snapshot("waiting-file", true));
            } else if (e.getRequestMethod().equals("PUT")) {
                puts.incrementAndGet();
                assertEquals("PDF bytes", new String(e.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                uploaded.set(true);
                respond(e, 200, "{}");
            } else {
                int query = queries.incrementAndGet();
                if (expired.getAndSet(false)) { respond(e, 404, "{}"); }
                else if (remoteFailed.get()) { respond(e, 200, snapshot("failed", false)); }
                else { respond(e, 200, snapshot(uploaded.get() && query > 1 ? "completed" : "running", false)); }
            }
        });
        server.createContext("/parser/result", e -> {
            try {
                byte[] zip = brokenPackage.get() ? new byte[]{1, 2} : MineruTestPackage.zip();
                leaseLost.set(true);
                e.sendResponseHeaders(200, zip.length); e.getResponseBody().write(zip); e.close();
                // // Used by the lease-loss reporter below.
            } catch (Exception ex) { throw new IOException(ex); }
        });
        server.start();
        pdf = temp.resolve("source.pdf"); Files.writeString(pdf, "PDF bytes");
        FileProperties files = new FileProperties(); files.setLocation(temp.toString());
        artifacts = new ParsingArtifactStore(properties, files);
        state = mock(ParseJobStateStore.class);
        when(state.completedArtifacts(anyLong(), anyString())).thenReturn(List.of());
        service = new MineruDocumentParsingService(properties, List.of(new MineruOfficialClient(properties, json), new MineruTasksClient(properties, json)), state,
                artifacts, new MineruResultAdapter(json));
        job = DocumentIngestJob.builder().id(10L).documentId(1L).leaseOwner("worker").leaseToken("token").build();
        document = new SourceDocument(); document.setId(1L); document.setTitle("原始.pdf");
    }

    @AfterEach void teardown() { server.stop(0); }

    @Test
    void parsesUploadsOnceAndReusesArtifactsAfterIndexingFailure() {
        var parsed = service.parse(pdf, document, job, IngestionProgressReporter.noop());
        assertEquals("4.1.0", parsed.parserVersion());
        assertEquals(4, parsed.blocks().size());
        assertEquals("查看[链接](https://example.com)`a()`$x+y$", parsed.blocks().get(1).text());
        assertEquals(List.of("员工", "100"), parsed.blocks().get(2).tableRows().get(1));
        assertEquals(1, parsed.blocks().getFirst().page());
        assertNotNull(job.getParseArtifactPath());
        assertEquals(parsed, service.parse(pdf, document, job, IngestionProgressReporter.noop()));
        assertEquals(1, posts.get()); assertEquals(1, puts.get());
        verify(state, atLeast(3)).save(job);
    }

    @Test
    void resumesRecordedTaskAfterLeaseTakeover() {
        uploaded.set(true);
        job.setParseFingerprint(fingerprint()); job.setParseTaskId("job"); job.setParseFileId("file");
        service.parse(pdf, document, job, IngestionProgressReporter.noop());
        assertEquals(0, posts.get()); assertEquals(0, puts.get());
        assertNotNull(job.getParseArtifactPath());
    }

    @Test
    void reusesPublishedArtifactFromPreviousIngestionJob() {
        var first = service.parse(pdf, document, job, IngestionProgressReporter.noop());
        var next = DocumentIngestJob.builder().id(11L).documentId(1L).build();
        when(state.completedArtifacts(eq(1L), anyString())).thenReturn(List.of(job));
        assertEquals(first, service.parse(pdf, document, next, IngestionProgressReporter.noop()));
        assertEquals(job.getParseArtifactPath(), next.getParseArtifactPath());
        assertEquals(1, posts.get());
    }

    @Test
    void recreatesExpiredTaskAndDefersFailedTaskToIngestionRetry() {
        job.setParseFingerprint(fingerprint()); job.setParseTaskId("expired"); job.setParseFileId("file");
        expired.set(true);
        service.parse(pdf, document, job, IngestionProgressReporter.noop());
        assertEquals(1, posts.get());
        job.setParseArtifactPath(null);
        when(state.completedArtifacts(anyLong(), anyString())).thenReturn(List.of());
        remoteFailed.set(true);
        assertThrows(IllegalStateException.class, () -> service.parse(pdf, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseTaskId());
        assertEquals(1, posts.get());
    }

    @Test
    void doesNotPublishLateResultAfterLeaseLoss() {
        IngestionProgressReporter guard = new IngestionProgressReporter() {
            public void report(String phase, int current, int total) { assertOwned(); }
            public void assertOwned() {
                if (leaseLost.get()) { throw new IngestionLeaseLostException(job.getId()); }
            }
        };
        assertThrows(IngestionLeaseLostException.class, () -> service.parse(pdf, document, job, guard));
        assertNull(job.getParseArtifactPath());
    }

    @Test
    void partialArtifactIsNeverPublished() {
        brokenPackage.set(true);
        assertThrows(IllegalStateException.class, () -> service.parse(pdf, document, job, IngestionProgressReporter.noop()));
        assertNull(job.getParseArtifactPath());
    }

    @Test
    void waitTimeoutKeepsReceiptForRecovery() {
        properties.setWaitTimeoutMs(60);
        properties.setPollIntervalMs(100);
        // Resume an already accepted, still running task without uploading.
        job.setParseFingerprint(fingerprint()); job.setParseTaskId("job"); job.setParseFileId("file");
        assertThrows(IllegalStateException.class, () -> service.parse(pdf, document, job, IngestionProgressReporter.noop()));
        assertEquals("job", job.getParseTaskId());
        assertNull(job.getParseArtifactPath());
    }

    @Test
    void fingerprintChangesWithParserConfigurationAndRoutingIsPdfOnly() {
        String previous = service.fingerprint("hash");
        properties.setServiceVersion("4.1.1");
        assertNotEquals(previous, service.fingerprint("hash"));
        assertTrue(service.supports(".PDF")); assertFalse(service.supports(".docx"));
        properties.setEnabled(false); assertFalse(service.supports(".pdf"));
    }

    String fingerprint() {
        try {
            String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(pdf)));
            return service.fingerprint(hash);
        } catch (Exception e) { throw new AssertionError(e); }
    }

    String snapshot(String status, boolean upload) {
        String action = upload ? ",\"upload\":{\"url\":\"" + properties.getBaseUrl()
                + "/v1/tasks/job/uploads/file\",\"headers\":{}}" : "";
        String result = status.equals("completed") ? ",\"result_url\":\"" + properties.getBaseUrl() + "/result\"" : "";
        return "{\"task_id\":\"job\",\"status\":\"" + status + "\",\"files\":[{\"file_id\":\"file\",\"status\":\""
                + status + "\"" + action + result + "}]}";
    }

    static void respond(HttpExchange e, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json");
        e.sendResponseHeaders(status, bytes.length); e.getResponseBody().write(bytes); e.close();
    }
}
