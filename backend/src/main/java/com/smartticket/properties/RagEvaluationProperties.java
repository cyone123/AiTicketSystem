package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Component
@ConfigurationProperties(prefix = "rag.evaluation")
public class RagEvaluationProperties {

    private boolean enabled = true;
    private Trace trace = new Trace();
    private Worker worker = new Worker();
    private Evaluator evaluator = new Evaluator();
    private Thresholds thresholds = new Thresholds();

    @Data
    public static class Trace {
        private boolean enabled = true;
        private double sampleRate = 1.0;
        private int retentionDays = 30;
        private int maxQuestionChars = 1000;
        private int maxAnswerPreviewChars = 1000;
        private int maxQueryChars = 1000;
    }

    @Data
    public static class Worker {
        private String token = "dev-rag-eval-worker-token";
        private int claimLimit = 1;
    }

    @Data
    public static class Evaluator {
        private String provider = "ragas";
        private String judgeModel = "default";
        private String workerVersion = "local-dev";
    }

    @Data
    public static class Thresholds {
        private double hitAtK = 0.80;
        private double contextRecall = 0.70;
        private double faithfulness = 0.75;
        private double answerCorrectness = 0.70;
        private double routeAccuracy = 0.90;
        private double knowledgeBaseRouteExactMatch = 0.90;
        private double knowledgeBasePrecision = 0.90;
        private double knowledgeBaseRecall = 0.90;
        private long maxLatencyMs = 30000;
        private Map<String, Double> custom = new LinkedHashMap<>();
    }
}
