package com.smartticket.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "document.storage")
public class DocumentStorageProperties {
    private Backend backend = Backend.LOCAL;
    private final Minio minio = new Minio();

    public enum Backend {
        LOCAL, MINIO
    }

    @Getter
    @Setter
    public static class Minio {
        private String endpoint;
        private String bucket;
        private String accessKey;
        private String secretKey;
    }
}
