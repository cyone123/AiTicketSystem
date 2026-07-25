package com.smartticket.ai.preprocessor;

import com.smartticket.properties.DocumentIngestionProperties;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class IngestionRunContext {

    private Long jobId;
    private String ingestVersion;
    private Integer embeddingBatchSize;
    private Integer embeddingConcurrency;
    private Integer embeddingMaxInFlightPerDocument;
    private Integer vectorWriteBatchSize;
    private Integer elasticsearchBulkBatchSize;
    private Integer maxChunkCount;
    private IngestionProgressReporter progressReporter;
    @Builder.Default
    private IngestionMetrics metrics = new IngestionMetrics();

    public static IngestionRunContext legacy() {
        DocumentIngestionProperties defaults = new DocumentIngestionProperties();
        return from(null, null, defaults, IngestionProgressReporter.noop());
    }

    public static IngestionRunContext from(Long jobId,
                                           String ingestVersion,
                                           DocumentIngestionProperties properties,
                                           IngestionProgressReporter progressReporter) {
        return IngestionRunContext.builder()
                .jobId(jobId)
                .ingestVersion(ingestVersion)
                .embeddingBatchSize(properties.getEmbeddingBatchSize())
                .embeddingConcurrency(properties.getEmbeddingConcurrency())
                .embeddingMaxInFlightPerDocument(properties.getEmbeddingMaxInFlightPerDocument())
                .vectorWriteBatchSize(properties.getVectorWriteBatchSize())
                .elasticsearchBulkBatchSize(properties.getElasticsearchBulkBatchSize())
                .maxChunkCount(properties.getMaxChunkCount())
                .progressReporter(progressReporter == null ? IngestionProgressReporter.noop() : progressReporter)
                .metrics(new IngestionMetrics())
                .build();
    }

    public IngestionProgressReporter reporter() {
        return progressReporter == null ? IngestionProgressReporter.noop() : progressReporter;
    }
}
