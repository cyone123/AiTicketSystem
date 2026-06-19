package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.reranker")
public class RerankerProperties {

    private Boolean enabled = false;
    private String provider = "cohere";
    private String apiKey;
    private String modelName = "rerank-v3.5";
    private Double minScore = 0.0;

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
