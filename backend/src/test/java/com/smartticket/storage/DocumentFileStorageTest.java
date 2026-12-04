package com.smartticket.storage;

import com.smartticket.properties.DocumentStorageProperties;
import com.smartticket.properties.DocumentStorageProperties.Backend;
import com.smartticket.properties.FileProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DocumentFileStorageTest {
    @TempDir
    Path localDirectory;

    @Test
    void readsAndDeletesLocalFilesWithoutMinioConfiguration() throws IOException {
        var storage = new DocumentFileStorage(fileProperties(), new DocumentStorageProperties());
        String name = storage.newStorageName("existing.txt");
        assertEquals("existing.txt", name);
        storage.store(name, upload());
        try (var source = storage.open(name)) {
            assertEquals(localDirectory.resolve(name), source.path());
            assertEquals("handbook", Files.readString(source.path()));
        }
        assertTrue(Files.exists(localDirectory.resolve(name)));
        storage.delete(name);
        assertFalse(Files.exists(localDirectory.resolve(name)));
    }

    @Test
    void usesRecordedStorageAfterSwitchingTheUploadBackend() throws IOException {
        var object = new AtomicReference<byte[]>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/documents", exchange -> {
            try (exchange) {
                if ("location=".equals(exchange.getRequestURI().getRawQuery())
                        || "location".equals(exchange.getRequestURI().getRawQuery())) {
                    exchange.getResponseHeaders().set("Content-Type", "application/xml");
                    respond(exchange, "<LocationConstraint>us-east-1</LocationConstraint>".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (!"/documents/remote.txt".equals(exchange.getRequestURI().getPath())) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                switch (exchange.getRequestMethod()) {
                    case "PUT" -> {
                        object.set(exchange.getRequestBody().readAllBytes());
                        exchange.getResponseHeaders().set("ETag", "\"test-object\"");
                        exchange.sendResponseHeaders(200, -1);
                    }
                    case "GET" -> respond(exchange, object.get());
                    case "DELETE" -> {
                        object.set(null);
                        exchange.sendResponseHeaders(204, -1);
                    }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            }
        });
        server.start();
        try {
            var settings = new DocumentStorageProperties();
            settings.setBackend(Backend.MINIO);
            settings.getMinio().setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
            settings.getMinio().setAccessKey("test-access");
            settings.getMinio().setSecretKey("test-secret");
            settings.getMinio().setBucket("documents");
            var storage = new DocumentFileStorage(fileProperties(), settings);
            Files.writeString(localDirectory.resolve("existing.txt"), "legacy");
            try (var source = storage.open("existing.txt")) {
                assertEquals("legacy", Files.readString(source.path()));
            }
            String name = storage.newStorageName("remote.txt");
            assertEquals("minio://documents/remote.txt", name);
            storage.store(name, upload());
            assertFalse(Files.exists(localDirectory.resolve("remote.txt")));

            settings.setBackend(Backend.LOCAL);
            settings.getMinio().setBucket(null);
            var localStorage = new DocumentFileStorage(fileProperties(), settings);
            assertEquals("new.txt", localStorage.newStorageName("new.txt"));
            Path downloaded;
            try (var source = localStorage.open(name)) {
                downloaded = source.path();
                assertEquals("remote.txt", downloaded.getFileName().toString());
                assertEquals("handbook", Files.readString(downloaded));
            }
            assertFalse(Files.exists(downloaded.getParent()));
            localStorage.delete(name);
            assertNull(object.get());
        } finally {
            server.stop(0);
        }
    }

    private FileProperties fileProperties() {
        var properties = new FileProperties();
        properties.setLocation(localDirectory.toString());
        return properties;
    }

    private MockMultipartFile upload() {
        return new MockMultipartFile("file", "handbook.txt", "text/plain",
                "handbook".getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange exchange, byte[] content) throws IOException {
        exchange.sendResponseHeaders(200, content.length);
        exchange.getResponseBody().write(content);
    }
}
