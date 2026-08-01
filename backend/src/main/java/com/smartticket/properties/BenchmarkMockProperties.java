package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    /** LOCAL_KB 路由固定选择的知识库；为空时选择当前目录中的第一个 ID。 */
    private List<Long> routeKnowledgeBaseIds = new ArrayList<>();
    private String transformedQuery = "benchmark-query";
    private int embeddingDimension = 1024;
    private long embeddingDelayMs = 25;
    private long seed = 20260728L;

    /**
     * 流式模型的按 modelId 覆盖项。未配置的字段继承上面的全局默认值，但每个 modelId
     * 仍会拥有独立的运行期策略快照与请求序列。
     */
    private Map<String, StreamingModel> models = new LinkedHashMap<>();

    @Data
    public static class StreamingModel {
        private Long firstTokenDelayMs;
        private Long tokenIntervalMs;
        private Integer tokenCount;
        private Double failureRate;
        private Integer failAfterTokens;
        private Long additionalDelayMs;
        private Boolean hang;
        private String responseTokenPrefix;
        private Long seed;
    }
}
