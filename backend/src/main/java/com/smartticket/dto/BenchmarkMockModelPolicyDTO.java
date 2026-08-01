package com.smartticket.dto;

import com.smartticket.ai.mock.BenchmarkMockMode;
import lombok.Data;

/** 运行期更新单个 benchmark Mock 模型的策略；空字段保持当前值。 */
@Data
public class BenchmarkMockModelPolicyDTO {
    private BenchmarkMockMode mode;
    private Long firstTokenDelayMs;
    private Long tokenIntervalMs;
    private Integer tokenCount;
    private Double failureRate;
    private Integer failAfterTokens;
    private Long additionalDelayMs;
    private Boolean hang;
    private String responseTokenPrefix;
    private Long seed;
    private Boolean resetSequence;
}
