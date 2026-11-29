package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.exception.IngestionLeaseLostException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.properties.FileProperties;
import com.smartticket.properties.MineruProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MineruProtocolAndArtifactsTest {
    @TempDir Path temp;
    final ObjectMapper json = new ObjectMapper();

    @Test
    void redirectsReevaluateOriginAndNeverLeakCredentialsToStorage() throws Exception {
        HttpServer api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        HttpServer storage = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> storageAuth = new AtomicReference<>();
        AtomicReference<String> putAuth = new AtomicReference<>();
        storage.createContext("/file", e -> {
            if (e.getRequestMethod().equals("PUT")) { putAuth.set(e.getRequestHeaders().getFirst("Authorization")); }
            else { storageAuth.set(e.getRequestHeaders().getFirst("Authorization")); }
            e.getRequestBody().readAllBytes(); MineruParsingServiceTest.respond(e, 200, "storage");
        });
        String storageUrl = "http://127.0.0.1:" + storage.getAddress().getPort() + "/file";
        api.createContext("/result", e -> {
            assertEquals("Bearer secret", e.getRequestHeaders().getFirst("Authorization"));
            e.getResponseHeaders().set("Location", storageUrl); e.sendResponseHeaders(302, -1); e.close();
        });
        api.start(); storage.start();
        try {
            var properties = new MineruProperties();
            properties.setBaseUrl("http://127.0.0.1:" + api.getAddress().getPort()); properties.setApiKey("secret");
            var client = new MineruTasksClient(properties, json);
            client.download(properties.getBaseUrl() + "/result", temp.resolve("download"));
            Path input = temp.resolve("input.pdf"); Files.writeString(input, "file");
            client.upload(json.readTree("{\"url\":\"" + storageUrl + "\",\"headers\":{\"Authorization\":\"Bearer secret\"}}"), input);
            assertNull(storageAuth.get()); assertNull(putAuth.get());
            assertEquals("storage", Files.readString(temp.resolve("download")));
        } finally { api.stop(0); storage.stop(0); }
    }

    @Test
    void authorizationFailureIsSanitizedAndCreationIsNotRetried() throws Exception {
        HttpServer api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger calls = new AtomicInteger();
        api.createContext("/v1/tasks", e -> {
            calls.incrementAndGet(); MineruParsingServiceTest.respond(e, 401, "private-secret-response");
        });
        api.start();
        try {
            var properties = new MineruProperties(); properties.setBaseUrl("http://127.0.0.1:" + api.getAddress().getPort());
            var client = new MineruTasksClient(properties, json);
            Path input = temp.resolve("input.pdf"); Files.writeString(input, "pdf");
            var error = assertThrows(MineruTasksClient.HttpFailure.class, () -> client.create(input, "a".repeat(64)));
            assertEquals(401, error.status()); assertEquals("MinerU HTTP 401", error.getMessage());
            assertEquals(1, calls.get());
        } finally { api.stop(0); }
    }

    @Test
    void unknownPostOutcomeIsNotRetried() throws Exception {
        HttpServer api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger calls = new AtomicInteger();
        api.createContext("/v1/tasks", e -> { calls.incrementAndGet(); MineruParsingServiceTest.respond(e, 202, "invalid-json"); });
        api.start();
        try {
            var properties = new MineruProperties(); properties.setBaseUrl("http://127.0.0.1:" + api.getAddress().getPort());
            var client = new MineruTasksClient(properties, json);
            Path input = temp.resolve("input.pdf"); Files.writeString(input, "pdf");
            assertThrows(java.io.IOException.class, () -> client.create(input, "a".repeat(64)));
            assertEquals(1, calls.get());
        } finally { api.stop(0); }
    }

    @Test
    void requestTimeoutIsBoundedAndSanitized() throws Exception {
        HttpServer api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        api.createContext("/v1/tasks/job", e -> {
            try { Thread.sleep(300); MineruParsingServiceTest.respond(e, 200, "{}"); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (java.io.IOException ignored) { e.close(); }
        });
        api.start();
        try {
            var properties = new MineruProperties(); properties.setBaseUrl("http://127.0.0.1:" + api.getAddress().getPort());
            properties.setRequestTimeoutMs(50);
            var error = assertThrows(java.io.IOException.class, () -> new MineruTasksClient(properties, json).query("job"));
            assertEquals("MinerU GET transport failed", error.getMessage());
        } finally { api.stop(0); }
    }

    @Test
    void downloadTimeoutAlsoCoversStalledResponseBody() throws Exception {
        HttpServer api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        api.createContext("/result", e -> {
            try {
                e.sendResponseHeaders(200, 100);
                e.getResponseBody().write(1); e.getResponseBody().flush();
                Thread.sleep(500);
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            finally { e.close(); }
        });
        api.start();
        try {
            var properties = new MineruProperties(); properties.setBaseUrl("http://127.0.0.1:" + api.getAddress().getPort());
            properties.setRequestTimeoutMs(100);
            var client = new MineruTasksClient(properties, json);
            assertThrows(java.io.IOException.class, () -> client.download(properties.getBaseUrl() + "/result", temp.resolve("partial")));
        } finally { api.stop(0); }
    }

    @Test
    void receiptsAndArtifactPublicationRequireCurrentLease() {
        var mapper = mock(DocumentIngestJobMapper.class);
        var store = new ParseJobStateStore(mapper);
        var job = DocumentIngestJob.builder().id(1L).leaseOwner("old").leaseToken("old-token").build();
        when(mapper.update(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenAnswer(call -> {
            var update = (com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<?>) call.getArgument(0);
            assertTrue(update.getSqlSegment().contains("lease_owner"));
            assertTrue(update.getSqlSegment().contains("lease_token"));
            assertTrue(update.getParamNameValuePairs().containsValue("old-token"));
            return 0;
        });
        assertThrows(IngestionLeaseLostException.class, () -> store.save(job));
    }

    @Test
    void rejectsEscapingArchivesAndLeavesPublishedArtifactsUntouched() throws Exception {
        var store = artifacts();
        Path first = store.attempt(1L, "fingerprint");
        Path second = store.attempt(1L, "fingerprint");
        assertNotEquals(first, second);
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) { MineruTestPackage.add(zip, "../../escape", new byte[]{1}); }
        Path zip = temp.resolve("bad.zip"); Files.write(zip, bytes.toByteArray());
        assertThrows(java.io.IOException.class, () -> store.extract(zip, second));
        assertFalse(Files.exists(first.resolve("escape")));
        assertThrows(java.io.IOException.class, () -> store.resolve("../outside"));
    }

    @Test
    void verifiesPackageSchemaAndAssets() throws Exception {
        var store = artifacts(); var adapter = new MineruResultAdapter(json);
        Path directory = store.attempt(1L, "fingerprint"); Path zip = temp.resolve("good.zip");
        Files.write(zip, MineruTestPackage.zip()); store.extract(zip, directory);
        var parsed = adapter.read(directory); adapter.validateAssets(directory, parsed);
        Files.delete(directory.resolve("images/a.png"));
        assertThrows(java.io.IOException.class, () -> adapter.validateAssets(directory, parsed));
        Files.writeString(directory.resolve("middle_json.json"), MineruTestPackage.MIDDLE.replace("docvortex.middle", "docvortex.model"));
        assertThrows(java.io.IOException.class, () -> adapter.read(directory));
    }

    @Test
    void deletingDocumentOnlyRemovesItsArtifacts() throws Exception {
        var store = artifacts(); Path first = store.attempt(1L, "f"); Path other = store.attempt(2L, "f");
        Files.writeString(first.resolve("file"), "one"); Files.writeString(other.resolve("file"), "two");
        store.deleteDocument(1L);
        assertFalse(Files.exists(first)); assertTrue(Files.exists(other.resolve("file")));
    }

    private ParsingArtifactStore artifacts() {
        var files = new FileProperties(); files.setLocation(temp.toString());
        return new ParsingArtifactStore(new MineruProperties(), files);
    }
}
