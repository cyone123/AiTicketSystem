package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Streaming model resilience settings shared by online chat and offline evaluation.
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.resilience")
public class ModelResilienceProperties {

    /**
     * Maximum idle time before the first token or between two stream chunks.
     * A timeout before the first token is retryable; a timeout after output started is not.
     */
    private long streamIdleTimeoutMs = 65_000L;
}
