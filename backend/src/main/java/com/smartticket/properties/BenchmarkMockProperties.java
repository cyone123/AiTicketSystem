package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 可复现压测所用的本地 Mock 模型参数。
 */
@Data
@Component
@ConfigurationProperties(prefix = "benchmark.mock")
public class BenchmarkMockProperties {

    /** benchmark profile 下是否用 Mock StreamingChatModel 替换默认流式模型。 */
    private boolean enabled = false;
    private long firstTokenDelayMs = 80;
    private long tokenIntervalMs = 20;
    private int tokenCount = 32;
    /** 0~1；按请求序号确定性采样，便于复现实验。 */
    private double failureRate = 0.0;
    /** 0 表示首 token 前失败，正数表示输出指定数量 token 后失败。 */
    private int failAfterTokens = 0;
    private String responseTokenPrefix = "mock-token-";
    private String routeAnswer = "LOCAL_KB";
    private String transformedQuery = "benchmark-query";
    private int embeddingDimension = 1024;
    private long embeddingDelayMs = 25;
    private long seed = 20260728L;
}
