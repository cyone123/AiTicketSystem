package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.elasticsearch")
public class ElasticsearchProperties {

    private String baseUrl = "http://localhost:9200";
    private String username;
    private String password;
    private String indexName = "smartticket-rag-chunks-v2";
    private Integer timeoutSeconds = 5;
    private String analyzer = "standard";

    private int vectorDimensions = 1024;
}
