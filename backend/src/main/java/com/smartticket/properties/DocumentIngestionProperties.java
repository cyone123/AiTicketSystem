package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.ingestion")
public class DocumentIngestionProperties {

    private Integer corePoolSize = 2;
    private Integer maxPoolSize = 4;
    private Integer queueCapacity = 100;
    private Integer leaseTimeoutSeconds = 300;
    private Integer retryLimit = 3;
    private Integer pollBatchSize = 4;
    private Integer pollDelayMs = 5000;
    private Integer embeddingBatchSize = 8;
    private Integer vectorWriteBatchSize = 8;
    private Integer elasticsearchBulkBatchSize = 100;
    private Integer maxChunkCount = 5000;
}
