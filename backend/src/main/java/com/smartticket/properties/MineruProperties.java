package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.parsing.mineru")
public class MineruProperties {
    public enum Provider { SELF_HOSTED, OFFICIAL }

    private boolean enabled = false;
    private Provider provider = Provider.SELF_HOSTED;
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
    private Official official = new Official();

    @Data
    public static class Official {
        private String modelVersion = "vlm";
        private String language = "ch";
        private boolean ocr = false;
        private boolean enableFormula = true;
        private boolean enableTable = true;
    }

    public String effectiveBaseUrl() {
        return provider == Provider.OFFICIAL && baseUrl.isBlank() ? "https://mineru.net" : baseUrl;
    }

    @jakarta.annotation.PostConstruct
    public void validate() {
        if (!enabled) { return; }
        java.net.URI base = java.net.URI.create(effectiveBaseUrl());
        if (base.getHost() == null || !("http".equals(base.getScheme()) || "https".equals(base.getScheme()))
                || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null) {
            throw new IllegalArgumentException("MinerU base-url must be an HTTP(S) service base without credentials or query");
        }
        if (pollIntervalMs <= 0 || connectTimeoutMs <= 0 || requestTimeoutMs <= 0 || waitTimeoutMs <= 0) {
            throw new IllegalArgumentException("MinerU timeouts and poll interval must be positive");
        }
        if (serviceVersion.isBlank()) { throw new IllegalArgumentException("MinerU service-version is required"); }
        if (provider == Provider.OFFICIAL) {
            if (apiKey.isBlank()) { throw new IllegalArgumentException("MinerU official API requires api-key"); }
            if (!java.util.List.of("vlm", "pipeline").contains(official.getModelVersion())) {
                throw new IllegalArgumentException("MinerU official PDF model-version must be vlm or pipeline");
            }
            if (!pageRange.isBlank()) {
                throw new IllegalArgumentException("MinerU official ingestion requires the complete PDF; leave page-range empty");
            }
        }
    }
}
