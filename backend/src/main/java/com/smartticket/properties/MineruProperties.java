package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.parsing.mineru")
public class MineruProperties {
    private boolean enabled = false;
    private String baseUrl = "";
    private String apiKey = "";
    private String serviceVersion = "4.1";
    private String tier = "standard";
    private String ocrMode = "auto";
    private String pageRange = "";
    private long pollIntervalMs = 2000;
    private long connectTimeoutMs = 10000;
    private long requestTimeoutMs = 120000;
    private long waitTimeoutMs = 1800000;
    private String artifactRoot = "";

    @jakarta.annotation.PostConstruct
    public void validate() {
        if (!enabled) { return; }
        java.net.URI base = java.net.URI.create(baseUrl);
        if (base.getHost() == null || !("http".equals(base.getScheme()) || "https".equals(base.getScheme()))
                || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null) {
            throw new IllegalArgumentException("MinerU base-url must be an HTTP(S) service base without credentials or query");
        }
        if (pollIntervalMs <= 0 || connectTimeoutMs <= 0 || requestTimeoutMs <= 0 || waitTimeoutMs <= 0) {
            throw new IllegalArgumentException("MinerU timeouts and poll interval must be positive");
        }
        if (serviceVersion.isBlank()) { throw new IllegalArgumentException("MinerU service-version is required"); }
    }
}
