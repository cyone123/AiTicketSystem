package com.smartticket.ai.parsing;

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
    private final MineruRemoteClient client;
    private final ParseJobStateStore state;
    private final ParsingArtifactStore artifacts;
    private final MineruResultAdapter adapter;

    public MineruDocumentParsingService(MineruProperties properties, java.util.List<MineruRemoteClient> clients,
                                        ParseJobStateStore state, ParsingArtifactStore artifacts,
                                        MineruResultAdapter adapter) {
        this.properties = properties;
        this.client = clients.stream().filter(c -> c.provider() == properties.getProvider()).findFirst()
                .orElseThrow(() -> new IllegalStateException("No MinerU client for the selected provider"));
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
            while (true) {
                reporter.assertOwned();
                if (System.nanoTime() >= deadline) { throw new IOException("MinerU parsing wait timed out"); }
                MineruRemoteClient.FileState remote;
                if (job.getParseTaskId() == null) {
                    MineruRemoteClient.Receipt receipt = client.submit(file, hash);
                    reporter.assertOwned();
                    job.setParseTaskId(receipt.taskId());
                    job.setParseFileId(receipt.fileId());
                    job.setParseUploadUrl(receipt.upload() == null ? null : receipt.upload().url());
                    job.setParseUploadCompleted(false);
                    job.setParseStartedAt(LocalDateTime.now());
                    job.setParseArtifactPath(null);
                    state.save(job); // Receipt is durable before uploading bytes.
                    remote = new MineruRemoteClient.FileState("waiting-file", receipt.upload(), null);
                } else {
                    try { remote = client.poll(job.getParseTaskId(), job.getParseFileId()); }
                    catch (MineruHttpTransport.HttpFailure e) {
                        if (e.status() != 404 && e.status() != 410) { throw e; }
                        reset(job, fingerprint);
                        state.save(job);
                        continue;
                    }
                }
                switch (remote.status()) {
                    case "completed" -> {
                        reporter.assertOwned();
                        Path directory = artifacts.attempt(document.getId(), fingerprint);
                        Path zip = directory.resolve("result.zip");
                        try {
                            client.download(remote.resultUrl(), zip);
                        } catch (MineruHttpTransport.HttpFailure e) {
                            if (e.status() == 404 || e.status() == 410) {
                                reset(job, fingerprint);
                                state.save(job);
                            }
                            // A fresh query on the next ingestion attempt renews signed URLs.
                            throw e;
                        }
                        reporter.assertOwned();
                        artifacts.extract(zip, directory);
                        ParsedDocument parsed = readResult(directory);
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
                        MineruRemoteClient.Upload upload = remote.upload();
                        if (upload == null && properties.getProvider() == MineruProperties.Provider.OFFICIAL
                                && job.getParseUploadUrl() != null) {
                            upload = new MineruRemoteClient.Upload(job.getParseUploadUrl(), java.util.Map.of());
                        }
                        if (upload != null && !Boolean.TRUE.equals(job.getParseUploadCompleted())) {
                            // Official upload URLs last 24h. An expired receipt is cleared, not silently retried forever.
                            if (properties.getProvider() == MineruProperties.Provider.OFFICIAL && job.getParseStartedAt() != null
                                    && job.getParseStartedAt().plusHours(24).isBefore(LocalDateTime.now())) {
                                reset(job, fingerprint);
                                state.save(job);
                                throw new IOException("MinerU official upload link expired");
                            }
                            reporter.assertOwned();
                            try {
                                client.upload(upload, file);
                            } catch (MineruHttpTransport.HttpFailure e) {
                                if (properties.getProvider() == MineruProperties.Provider.OFFICIAL
                                        && (e.status() == 403 || e.status() == 404 || e.status() == 410)) {
                                    reset(job, fingerprint);
                                    state.save(job);
                                }
                                throw e;
                            }
                            reporter.assertOwned();
                            job.setParseUploadCompleted(true);
                            job.setParseUploadUrl(null);
                            state.save(job); // A successful PUT must not be repeated while waiting for server confirmation.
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

    private ParsedDocument readResult(Path directory) throws IOException {
        return properties.getProvider() == MineruProperties.Provider.OFFICIAL
                ? adapter.readOfficial(directory, properties.getOfficial().getModelVersion()) : adapter.read(directory);
    }

    private ParsedDocument readPublished(String path) {
        if (path == null) { return null; }
        try {
            Path directory = artifacts.resolve(path);
            ParsedDocument parsed = readResult(directory);
            adapter.validateAssets(directory, parsed);
            return parsed;
        } catch (IOException e) { return null; }
    }

    private void reset(DocumentIngestJob job, String fingerprint) {
        job.setParseFingerprint(fingerprint);
        job.setParseTaskId(null);
        job.setParseFileId(null);
        job.setParseUploadUrl(null);
        job.setParseUploadCompleted(null);
        job.setParseStartedAt(null);
        job.setParseArtifactPath(null);
    }

    String fingerprint(String hash) {
        // Adapter contract changes also invalidate reuse; credentials never enter a persisted fingerprint.
        String config = String.join("\n", "middle-2.0-adapter-1", hash, properties.getBaseUrl(),
                properties.getServiceVersion(), properties.getTier(), properties.getOcrMode(), properties.getPageRange());
        if (properties.getProvider() == MineruProperties.Provider.OFFICIAL) {
            var options = properties.getOfficial();
            config = String.join("\n", "official-v4-content-list-adapter-1", hash, properties.effectiveBaseUrl(),
                    properties.getServiceVersion(), options.getModelVersion(), options.getLanguage(),
                    Boolean.toString(options.isOcr()), Boolean.toString(options.isEnableFormula()),
                    Boolean.toString(options.isEnableTable()));
        }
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
