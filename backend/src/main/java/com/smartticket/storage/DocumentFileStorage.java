package com.smartticket.storage;

import com.smartticket.properties.DocumentStorageProperties;
import com.smartticket.properties.DocumentStorageProperties.Backend;
import com.smartticket.properties.FileProperties;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.errors.MinioException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

@Slf4j
@Component
public class DocumentFileStorage {
    // Existing storage_name values are plain filenames. New MinIO values also record the bucket.
    private static final String MINIO_PREFIX = "minio://";

    private final FileProperties fileProperties;
    private final DocumentStorageProperties properties;
    private final MinioClient minioClient;

    public DocumentFileStorage(FileProperties fileProperties, DocumentStorageProperties properties) {
        this.fileProperties = fileProperties;
        this.properties = properties;
        var minio = properties.getMinio();
        boolean writeToMinio = properties.getBackend() == Backend.MINIO;
        if (writeToMinio && !StringUtils.hasText(minio.getBucket())) {
            throw new IllegalArgumentException("请配置 document.storage.minio.bucket");
        }
        if (writeToMinio || StringUtils.hasText(minio.getEndpoint())) {
            if (!StringUtils.hasText(minio.getEndpoint()) || !StringUtils.hasText(minio.getAccessKey())
                    || !StringUtils.hasText(minio.getSecretKey())) {
                throw new IllegalArgumentException("请配置 MinIO endpoint、access-key 和 secret-key");
            }
            minioClient = MinioClient.builder()
                    .endpoint(minio.getEndpoint())
                    .credentials(minio.getAccessKey(), minio.getSecretKey())
                    .build();
        } else {
            minioClient = null;
        }
    }

    public String newStorageName(String filename) {
        return properties.getBackend() == Backend.MINIO
                ? MINIO_PREFIX + properties.getMinio().getBucket() + "/" + filename
                : filename;
    }

    public void store(String storageName, MultipartFile file) throws IOException {
        if (!storageName.startsWith(MINIO_PREFIX)) {
            Path destination = localPath(storageName).toAbsolutePath();
            Files.createDirectories(destination.getParent());
            file.transferTo(destination.toFile());
            return;
        }
        MinioObject object = MinioObject.from(storageName);
        try (var input = file.getInputStream()) {
            requireMinio().putObject(PutObjectArgs.builder()
                    .bucket(object.bucket()).object(object.key())
                    .stream(input, file.getSize(), -1)
                    .contentType(file.getContentType())
                    .build());
        } catch (MinioException | GeneralSecurityException | IOException e) {
            throw new IOException("上传文档到 MinIO 失败", e);
        }
    }

    public SourceFile open(String storageName) throws IOException {
        if (!storageName.startsWith(MINIO_PREFIX)) {
            return new SourceFile(localPath(storageName), false);
        }
        MinioObject object = MinioObject.from(storageName);
        MinioClient client = requireMinio();
        Path directory = Files.createTempDirectory("smartticket-source-");
        SourceFile source = new SourceFile(directory.resolve(object.key()), true);
        try (var input = client.getObject(GetObjectArgs.builder()
                .bucket(object.bucket()).object(object.key()).build())) {
            Files.copy(input, source.path());
        } catch (MinioException | GeneralSecurityException | IOException | RuntimeException e) {
            source.close();
            throw new IOException("从 MinIO 读取原始文档失败", e);
        }
        return source;
    }

    public void delete(String storageName) throws IOException {
        if (!storageName.startsWith(MINIO_PREFIX)) {
            Files.deleteIfExists(localPath(storageName));
            return;
        }
        MinioObject object = MinioObject.from(storageName);
        try {
            requireMinio().removeObject(RemoveObjectArgs.builder()
                    .bucket(object.bucket()).object(object.key()).build());
        } catch (MinioException | GeneralSecurityException | IOException e) {
            throw new IOException("从 MinIO 删除原始文档失败", e);
        }
    }

    private Path localPath(String storageName) {
        return Path.of(fileProperties.getLocation(), storageName);
    }

    private MinioClient requireMinio() throws IOException {
        if (minioClient == null) {
            throw new IOException("访问已有 MinIO 文档需要配置 MinIO 连接");
        }
        return minioClient;
    }

    private record MinioObject(String bucket, String key) {
        static MinioObject from(String storageName) {
            int separator = storageName.indexOf('/', MINIO_PREFIX.length());
            return new MinioObject(storageName.substring(MINIO_PREFIX.length(), separator),
                    storageName.substring(separator + 1));
        }
    }

    public record SourceFile(Path path, boolean temporary) implements AutoCloseable {
        @Override
        public void close() {
            if (temporary) {
                try {
                    Files.deleteIfExists(path);
                    Files.deleteIfExists(path.getParent());
                } catch (IOException e) {
                    log.warn("清理入库临时文件失败: {}", path, e);
                }
            }
        }
    }
}
