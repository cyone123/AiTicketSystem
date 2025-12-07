package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@Data
@ConfigurationProperties(prefix = "embedding-store")
public class EmbeddingStoreProperties {
    private String host;
    private String password;
    private String user;
    private Integer port;
    private String database;
    private String table;
    private Integer dimension;
}
