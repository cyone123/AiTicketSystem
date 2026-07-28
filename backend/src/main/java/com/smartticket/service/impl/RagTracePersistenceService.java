package com.smartticket.service.impl;

import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.entity.RagTrace;
import com.smartticket.properties.RagEvaluationProperties;
import jakarta.annotation.Resource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class RagTracePersistenceService {

    @Resource
    private RagTraceServiceImpl traceService;

    @Resource
    private RagEvaluationProperties properties;

    @Async("aiMessagePersistExecutor")
    public void persistAsync(RagTraceCollector collector) {
        if (!shouldPersist(collector)) {
            return;
        }
        traceService.save(toEntity(collector));
    }

    public RagTrace persistNow(RagTraceCollector collector) {
        RagTrace trace = toEntity(collector);
        traceService.save(trace);
        return trace;
    }

    private boolean shouldPersist(RagTraceCollector collector) {
        if (collector == null || !properties.isEnabled() || !properties.getTrace().isEnabled()) {
            return false;
        }
        if (RagEvaluationConstants.TRACE_EVALUATION.equals(collector.getTraceType())) {
            return true;
        }
        double sampleRate = properties.getTrace().getSampleRate();
        return sampleRate >= 1.0 || ThreadLocalRandom.current().nextDouble() < sampleRate;
    }

    private RagTrace toEntity(RagTraceCollector collector) {
        RagTrace trace = new RagTrace();
        trace.setRequestId(collector.getRequestId());
        trace.setTraceType(collector.getTraceType());
        trace.setUserId(collector.getUserId());
        trace.setSessionId(collector.getSessionId());
        trace.setMessageIndex(collector.getMessageIndex());
        trace.setQuestion(truncate(collector.getQuestion(), properties.getTrace().getMaxQuestionChars()));
        trace.setAnswerPreview(truncate(collector.getAnswerPreview(), properties.getTrace().getMaxAnswerPreviewChars()));
        trace.setRouteDecision(collector.getRouteDecision());
        trace.setSelectedKnowledgeBaseIds(collector.selectedKnowledgeBaseIdsJson());
        trace.setTransformedQuery(truncate(collector.getTransformedQuery(), properties.getTrace().getMaxQueryChars()));
        trace.setVectorHits(collector.vectorHitsJson());
        trace.setBm25Hits(collector.bm25HitsJson());
        trace.setFusedHits(collector.fusedHitsJson());
        trace.setFinalChunkIds(collector.finalChunkIdsJson());
        trace.setRerankScores(collector.rerankScoresJson());
        trace.setModelId(collector.getModelId());
        trace.setFallbackModelId(collector.getFallbackModelId());
        trace.setLatencyMs(collector.getLatencyMs());
        trace.setTokenUsage(collector.getTokenUsage());
        trace.setErrorMessage(truncate(collector.getErrorMessage(), 1000));
        trace.setSampled(true);
        trace.setEvaluationLinked(RagEvaluationConstants.TRACE_EVALUATION.equals(collector.getTraceType()));
        trace.setCreateTime(LocalDateTime.now());
        return trace;
    }

    private String truncate(String value, int maxChars) {
        if (value == null || maxChars <= 0 || value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars);
    }
}
