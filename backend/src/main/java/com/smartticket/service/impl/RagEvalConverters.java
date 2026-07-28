package com.smartticket.service.impl;

import com.smartticket.entity.*;
import com.smartticket.vo.*;

final class RagEvalConverters {

    private RagEvalConverters() {
    }

    static RagEvalDatasetVO datasetVO(RagEvalDataset dataset, Long caseCount, Long enabledCaseCount) {
        return RagEvalDatasetVO.builder()
                .id(dataset.getId())
                .name(dataset.getName())
                .description(dataset.getDescription())
                .version(dataset.getVersion())
                .status(dataset.getStatus())
                .ownerId(dataset.getOwnerId())
                .createTime(dataset.getCreateTime())
                .updateTime(dataset.getUpdateTime())
                .caseCount(caseCount)
                .enabledCaseCount(enabledCaseCount)
                .build();
    }

    static RagEvalCaseVO caseVO(RagEvalCase evalCase) {
        return RagEvalCaseVO.builder()
                .id(evalCase.getId())
                .datasetId(evalCase.getDatasetId())
                .question(evalCase.getQuestion())
                .expectedAnswer(evalCase.getExpectedAnswer())
                .expectedRoute(evalCase.getExpectedRoute())
                .expectedKnowledgeBaseIds(evalCase.getExpectedKnowledgeBaseIds())
                .expectedSourceDocIds(evalCase.getExpectedSourceDocIds())
                .expectedChunkIds(evalCase.getExpectedChunkIds())
                .category(evalCase.getCategory())
                .difficulty(evalCase.getDifficulty())
                .tags(evalCase.getTags())
                .enabled(evalCase.getEnabled())
                .reviewStatus(evalCase.getReviewStatus())
                .createTime(evalCase.getCreateTime())
                .updateTime(evalCase.getUpdateTime())
                .build();
    }

    static RagEvalRunVO runVO(RagEvalRun run) {
        return RagEvalRunVO.builder()
                .id(run.getId())
                .datasetId(run.getDatasetId())
                .datasetVersion(run.getDatasetVersion())
                .name(run.getName())
                .status(run.getStatus())
                .modelId(run.getModelId())
                .promptSnapshot(run.getPromptSnapshot())
                .retrievalConfigSnapshot(run.getRetrievalConfigSnapshot())
                .evaluatorConfigSnapshot(run.getEvaluatorConfigSnapshot())
                .workerId(run.getWorkerId())
                .workerVersion(run.getWorkerVersion())
                .baselineRunId(run.getBaselineRunId())
                .aggregateMetrics(run.getAggregateMetrics())
                .thresholdResult(run.getThresholdResult())
                .errorMessage(run.getErrorMessage())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .createTime(run.getCreateTime())
                .updateTime(run.getUpdateTime())
                .build();
    }

    static RagEvalCaseResultVO resultVO(RagEvalCaseResult result, RagEvalCase evalCase) {
        return RagEvalCaseResultVO.builder()
                .id(result.getId())
                .runId(result.getRunId())
                .caseId(result.getCaseId())
                .traceId(result.getTraceId())
                .answer(result.getAnswer())
                .metrics(result.getMetrics())
                .passFlag(result.getPassFlag())
                .latencyMs(result.getLatencyMs())
                .tokenUsage(result.getTokenUsage())
                .routeDecision(result.getRouteDecision())
                .selectedKnowledgeBaseIds(result.getSelectedKnowledgeBaseIds())
                .retrievedChunkIds(result.getRetrievedChunkIds())
                .finalChunkIds(result.getFinalChunkIds())
                .errorMessage(result.getErrorMessage())
                .reviewStatus(result.getReviewStatus())
                .createTime(result.getCreateTime())
                .updateTime(result.getUpdateTime())
                .evalCase(evalCase == null ? null : caseVO(evalCase))
                .build();
    }

    static RagTraceVO traceVO(RagTrace trace) {
        return RagTraceVO.builder()
                .id(trace.getId())
                .requestId(trace.getRequestId())
                .traceType(trace.getTraceType())
                .userId(trace.getUserId())
                .sessionId(trace.getSessionId())
                .messageIndex(trace.getMessageIndex())
                .question(trace.getQuestion())
                .answerPreview(trace.getAnswerPreview())
                .routeDecision(trace.getRouteDecision())
                .selectedKnowledgeBaseIds(trace.getSelectedKnowledgeBaseIds())
                .transformedQuery(trace.getTransformedQuery())
                .vectorHits(trace.getVectorHits())
                .bm25Hits(trace.getBm25Hits())
                .fusedHits(trace.getFusedHits())
                .finalChunkIds(trace.getFinalChunkIds())
                .rerankScores(trace.getRerankScores())
                .modelId(trace.getModelId())
                .fallbackModelId(trace.getFallbackModelId())
                .latencyMs(trace.getLatencyMs())
                .tokenUsage(trace.getTokenUsage())
                .feedback(trace.getFeedback())
                .errorMessage(trace.getErrorMessage())
                .sampled(trace.getSampled())
                .evaluationLinked(trace.getEvaluationLinked())
                .createTime(trace.getCreateTime())
                .build();
    }
}
