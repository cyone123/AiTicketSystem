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
    private Integer maximumPoolSize = 8;
    private Integer minimumIdle = 1;
    private Long connectionTimeoutMs = 10000L;
    private Long idleTimeoutMs = 600000L;
    private Long maxLifetimeMs = 1800000L;
}
