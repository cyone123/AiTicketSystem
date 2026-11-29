package com.smartticket.ai.parsing;

import com.smartticket.properties.FileProperties;
import com.smartticket.properties.MineruProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.zip.ZipInputStream;

@Slf4j
@Component
public class ParsingArtifactStore {
    private final Path root;

    public ParsingArtifactStore(MineruProperties properties, FileProperties files) {
        root = (properties.getArtifactRoot().isBlank()
                ? Path.of(files.getLocation(), "parsing-artifacts") : Path.of(properties.getArtifactRoot()))
                .toAbsolutePath().normalize();
    }

    public Path attempt(Long documentId, String fingerprint) throws IOException {
        Path path = root.resolve(documentId.toString()).resolve(fingerprint).resolve("attempt-" + UUID.randomUUID());
        Files.createDirectories(path);
        return path;
    }

    public Path resolve(String relative) throws IOException {
        Path path = root.resolve(relative).normalize();
        if (!path.startsWith(root) || path.equals(root)) { throw new IOException("Invalid parsing artifact path"); }
        return path;
    }

    public String relative(Path path) { return root.relativize(path).toString().replace('\\', '/'); }

    public void extract(Path archive, Path destination) throws IOException {
        Path directory = destination.toAbsolutePath().normalize();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            java.util.zip.ZipEntry entry;
            int entries = 0;
            while ((entry = zip.getNextEntry()) != null) {
                // Backslashes are separators on Windows even in a ZIP written on Linux.
                Path output = directory.resolve(entry.getName().replace('\\', '/')).normalize();
                if (!output.startsWith(directory) || output.equals(directory) || ++entries > 100000) {
                    throw new IOException("Invalid MinerU archive entry");
                }
                if (entry.isDirectory()) { Files.createDirectories(output); }
                else {
                    Files.createDirectories(output.getParent());
                    Files.copy(zip, output);
                }
            }
        }
    }

    public void deleteDocument(Long documentId) {
        Path directory = root.resolve(documentId.toString()).normalize();
        if (!directory.startsWith(root) || directory.equals(root)) { throw new IllegalArgumentException("Invalid document ID"); }
        try {
            if (Files.exists(directory)) {
                try (var paths = Files.walk(directory)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) { Files.delete(path); }
                }
            }
        } catch (IOException e) {
            log.warn("Could not clean parsing artifacts for documentId={}", documentId);
        }
    }
}
