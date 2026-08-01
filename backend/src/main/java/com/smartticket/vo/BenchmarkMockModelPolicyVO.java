package com.smartticket.vo;

import com.smartticket.ai.mock.BenchmarkMockMode;
import lombok.Builder;
import lombok.Data;

/** 可公开给 benchmark 管理员的 Mock 策略快照，不包含模型密钥或连接信息。 */
@Data
@Builder
public class BenchmarkMockModelPolicyVO {
    private String modelId;
    private BenchmarkMockMode mode;
    private long firstTokenDelayMs;
    private long tokenIntervalMs;
    private int tokenCount;
    private double failureRate;
    private int failAfterTokens;
    private long additionalDelayMs;
    private boolean hang;
    private String responseTokenPrefix;
    private long seed;
    private long requestSequence;
    private boolean runtimeModified;
}
