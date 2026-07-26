package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "rag.ingestion")
public class DocumentIngestionProperties {

    private Integer workerCount = 4;
    private Integer heartbeatThreadCount = 1;
    private Integer heartbeatIntervalSeconds = 30;
    private Integer leaseTimeoutSeconds = 300;
    private Integer retryLimit = 3;
    private Integer pollDelayMs = 5000;
    private Integer progressMinIntervalMs = 2000;
    private Integer progressMinPercent = 5;
    private Integer embeddingConcurrency = 4;
    private Integer embeddingQueueCapacity = 8;
    private Integer embeddingMaxInFlightPerDocument = 2;
    private Integer embeddingBatchSize = 8;
    private Integer vectorWriteBatchSize = 8;
    private Integer elasticsearchBulkBatchSize = 100;
    private Integer maxChunkCount = 5000;
    private Integer batchMetricsPollDelayMs = 5000;
    private Long batchMetricsTimeoutMs = 7200000L;
    private Integer batchMetricsMaxTracked = 200;
}
