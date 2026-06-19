package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.elasticsearch")
public class ElasticsearchProperties {

    private Boolean enabled = false;
    private String baseUrl = "http://localhost:9200";
    private String username;
    private String password;
    private String indexName = "smartticket-rag-chunks";
    private Integer timeoutSeconds = 5;
    private String analyzer = "standard";

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
