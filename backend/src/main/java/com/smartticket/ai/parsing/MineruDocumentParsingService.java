package com.smartticket.ai.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.constant.DocumentIngestJobPhase;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import com.smartticket.properties.MineruProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Objects;

@Service
@Slf4j
public class MineruDocumentParsingService implements DocumentParsingService {
    private final MineruProperties properties;
    private final MineruTasksClient client;
    private final ParseJobStateStore state;
    private final ParsingArtifactStore artifacts;
    private final MineruResultAdapter adapter;

    public MineruDocumentParsingService(MineruProperties properties, MineruTasksClient client,
                                        ParseJobStateStore state, ParsingArtifactStore artifacts,
                                        MineruResultAdapter adapter) {
        this.properties = properties;
        this.client = client;
        this.state = state;
        this.artifacts = artifacts;
        this.adapter = adapter;
    }

    @Override
    public boolean supports(String extension) {
        return properties.isEnabled() && extension.equalsIgnoreCase(".pdf");
    }

    @Override
    public ParsedDocument parse(Path file, SourceDocument document, DocumentIngestJob job,
                                 IngestionProgressReporter reporter) {
        if (job == null) { throw new IllegalStateException("MinerU parsing requires a durable ingestion job"); }
        try {
            reporter.assertOwned();
            String hash = sha256(file);
            String fingerprint = fingerprint(hash);
            if (!Objects.equals(fingerprint, job.getParseFingerprint())) {
                reset(job, fingerprint);
                state.save(job);
            }
            ParsedDocument cached = readPublished(job.getParseArtifactPath());
            if (cached != null) {
                reporter.assertOwned();
                log.info("MinerU artifact cache hit, jobId={}, documentId={}", job.getId(), document.getId());
                return cached;
            }
            for (DocumentIngestJob previous : state.completedArtifacts(document.getId(), fingerprint)) {
                cached = readPublished(previous.getParseArtifactPath());
                if (cached != null) {
                    reporter.assertOwned();
                    job.setParseArtifactPath(previous.getParseArtifactPath());
                    state.save(job);
                    log.info("MinerU artifact reused from prior job, jobId={}, documentId={}", job.getId(), document.getId());
                    return cached;
                }
            }
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(properties.getWaitTimeoutMs());
            boolean uploaded = false;
            while (true) {
                reporter.assertOwned();
                if (System.nanoTime() >= deadline) { throw new IOException("MinerU parsing wait timed out"); }
                JsonNode snapshot;
                if (job.getParseTaskId() == null) {
                    snapshot = client.create(file, hash);
                    reporter.assertOwned();
                    job.setParseTaskId(snapshot.required("task_id").asText());
                    job.setParseFileId(snapshot.required("files").required(0).required("file_id").asText());
                    job.setParseStartedAt(LocalDateTime.now());
                    job.setParseArtifactPath(null);
                    state.save(job); // Receipt is durable before uploading bytes.
                } else {
                    try { snapshot = client.query(job.getParseTaskId()); }
                    catch (MineruTasksClient.HttpFailure e) {
                        if (e.status() != 404 && e.status() != 410) { throw e; }
                        reset(job, fingerprint);
                        state.save(job);
                        continue;
                    }
                }
                JsonNode remote = findFile(snapshot, job.getParseFileId());
                switch (remote.required("status").asText()) {
                    case "completed" -> {
                        reporter.assertOwned();
                        Path directory = artifacts.attempt(document.getId(), fingerprint);
                        Path zip = directory.resolve("result.zip");
                        try {
                            client.download(remote.required("result_url").asText(), zip);
                        } catch (MineruTasksClient.HttpFailure e) {
                            if (e.status() == 404 || e.status() == 410) {
                                reset(job, fingerprint);
                                state.save(job);
                            }
                            // A fresh query on the next ingestion attempt renews signed URLs.
                            throw e;
                        }
                        reporter.assertOwned();
                        artifacts.extract(zip, directory);
                        ParsedDocument parsed = adapter.read(directory);
                        adapter.validateAssets(directory, parsed);
                        reporter.assertOwned();
                        job.setParseArtifactPath(artifacts.relative(directory));
                        state.save(job); // Publication is fenced; late attempts keep only unreferenced files.
                        log.info("MinerU parsing completed, jobId={}, documentId={}, parserVersion={}, blockCount={}",
                                job.getId(), document.getId(), parsed.parserVersion(), parsed.blocks().size());
                        return parsed;
                    }
                    case "failed", "canceled" -> {
                        reset(job, fingerprint);
                        state.save(job);
                        // Defer a new remote creation to the existing ingestion retry lifecycle.
                        throw new IOException("MinerU parsing failed or was canceled");
                    }
                    case "waiting-file" -> {
                        if (remote.hasNonNull("upload") && !uploaded) {
                            reporter.assertOwned();
                            client.upload(remote.get("upload"), file);
                            uploaded = true; // Do not repeat a successful PUT while awaiting confirmation.
                        }
                    }
                    case "pending", "running" -> { }
                    default -> throw new IOException("Unknown MinerU file status");
                }
                reporter.report(DocumentIngestJobPhase.PARSING, 0, 0);
                long remainingMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remainingMs > 0) { Thread.sleep(Math.min(properties.getPollIntervalMs(), remainingMs)); }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("MinerU parsing interrupted");
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    private JsonNode findFile(JsonNode snapshot, String fileId) throws IOException {
        for (JsonNode file : snapshot.path("files")) {
            if (fileId.equals(file.path("file_id").asText())) { return file; }
        }
        throw new IOException("MinerU task response is missing the recorded file ID");
    }

    private ParsedDocument readPublished(String path) {
        if (path == null) { return null; }
        try {
            Path directory = artifacts.resolve(path);
            ParsedDocument parsed = adapter.read(directory);
            adapter.validateAssets(directory, parsed);
            return parsed;
        } catch (IOException e) { return null; }
    }

    private void reset(DocumentIngestJob job, String fingerprint) {
        job.setParseFingerprint(fingerprint);
        job.setParseTaskId(null);
        job.setParseFileId(null);
        job.setParseStartedAt(null);
        job.setParseArtifactPath(null);
    }

    String fingerprint(String hash) {
        // Adapter contract changes also invalidate reuse; credentials never enter a persisted fingerprint.
        String config = String.join("\n", "middle-2.0-adapter-1", hash, properties.getBaseUrl(),
                properties.getServiceVersion(), properties.getTier(), properties.getOcrMode(), properties.getPageRange());
        return HexFormat.of().formatHex(digest().digest(config.getBytes(StandardCharsets.UTF_8)));
    }

    private String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        try (var in = new DigestInputStream(Files.newInputStream(file), digest)) { in.transferTo(java.io.OutputStream.nullOutputStream()); }
        return HexFormat.of().formatHex(digest.digest());
    }

    private MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
