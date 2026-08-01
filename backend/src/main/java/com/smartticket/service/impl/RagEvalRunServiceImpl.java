package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.ai.config.RetrievalConfigSnapshotProvider;
import com.smartticket.dto.*;
import com.smartticket.entity.RagEvalCase;
import com.smartticket.entity.RagEvalCaseResult;
import com.smartticket.entity.RagEvalDataset;
import com.smartticket.entity.RagEvalRun;
import com.smartticket.entity.SystemPrompt;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.RagEvalCaseMapper;
import com.smartticket.mapper.RagEvalCaseResultMapper;
import com.smartticket.mapper.RagEvalDatasetMapper;
import com.smartticket.mapper.RagEvalRunMapper;
import com.smartticket.result.PageResult;
import com.smartticket.service.IRagEvalRunService;
import com.smartticket.vo.RagEvalCaseResultVO;
import com.smartticket.vo.RagEvalRunComparisonVO;
import com.smartticket.vo.RagEvalRunVO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class RagEvalRunServiceImpl extends ServiceImpl<RagEvalRunMapper, RagEvalRun>
        implements IRagEvalRunService {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private RagEvalRunMapper runMapper;
    @Resource
    private RagEvalDatasetMapper datasetMapper;
    @Resource
    private RagEvalCaseMapper caseMapper;
    @Resource
    private RagEvalCaseResultMapper resultMapper;
    @Resource
    private RagEvalValidationService validationService;
    @Resource
    private RetrievalConfigSnapshotProvider retrievalConfigSnapshotProvider;
    @Resource
    private SystemPromptServiceImpl systemPromptService;

    @Override
    public RagEvalRunVO createRun(RagEvalRunCreateDTO dto) {
        validationService.validateRun(dto);
        RagEvalDataset dataset = datasetMapper.selectById(dto.getDatasetId());
        if (dataset == null) {
            throw new BusinessException("评估数据集不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        RagEvalRun run = new RagEvalRun();
        run.setDatasetId(dataset.getId());
        run.setDatasetVersion(dataset.getVersion());
        run.setName(StringUtils.hasText(dto.getName()) ? dto.getName() : dataset.getName() + " #" + now);
        run.setStatus(RagEvaluationConstants.RUN_PENDING);
        run.setModelId(dto.getModelId());
        run.setPromptSnapshot(resolvePromptSnapshot(dto.getPromptSnapshot()));
        // 检索快照必须来自服务端实际生效配置，不能信任客户端手工声明。
        run.setRetrievalConfigSnapshot(retrievalConfigSnapshotProvider.currentSnapshot());
        run.setEvaluatorConfigSnapshot(dto.getEvaluatorConfigSnapshot());
        run.setBaselineRunId(dto.getBaselineRunId());
        run.setCreateTime(now);
        run.setUpdateTime(now);
        save(run);
        return RagEvalConverters.runVO(run);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalRunVO claimPendingRun(RagEvalWorkerClaimDTO dto) {
        QueryWrapper<RagEvalRun> wrapper = new QueryWrapper<RagEvalRun>()
                .eq("status", RagEvaluationConstants.RUN_PENDING)
                .orderByAsc("create_time")
                .last("limit 1");
        RagEvalRun run = runMapper.selectOne(wrapper);
        if (run == null) {
            return null;
        }
        int updated = runMapper.claimPendingRun(run.getId(), dto.getWorkerId(), dto.getWorkerVersion());
        if (updated != 1) {
            return null;
        }
        RagEvalRun claimed = runMapper.selectById(run.getId());
        // Worker 真正开始执行时再刷新一次，防止排队期间服务配置发生变化。
        claimed.setRetrievalConfigSnapshot(retrievalConfigSnapshotProvider.currentSnapshot());
        claimed.setUpdateTime(LocalDateTime.now());
        runMapper.updateById(claimed);
        return RagEvalConverters.runVO(claimed);
    }

    @Override
    public String executionPromptSnapshot(Long runId, String workerPromptSnapshot) {
        if (runId == null) {
            throw new BusinessException("Worker评估必须指定runId");
        }
        RagEvalRun run = requireRun(runId);
        if (!RagEvaluationConstants.RUN_RUNNING.equals(run.getStatus())) {
            throw new BusinessException("评估运行未处于RUNNING状态");
        }
        if (!StringUtils.hasText(run.getPromptSnapshot())) {
            throw new BusinessException("评估运行缺少冻结Prompt，无法执行");
        }
        if (!Objects.equals(run.getPromptSnapshot(), workerPromptSnapshot)) {
            throw new BusinessException("Worker Prompt与评估运行冻结快照不一致");
        }
        return run.getPromptSnapshot();
    }

    @Override
    public List<RagEvalCaseDTO> enabledCases(Long runId) {
        RagEvalRun run = requireRun(runId);
        List<RagEvalCase> cases = caseMapper.selectList(new QueryWrapper<RagEvalCase>()
                .eq("dataset_id", run.getDatasetId())
                .eq("enabled", true)
                .eq("review_status", RagEvaluationConstants.CASE_READY)
                .orderByAsc("id"));
        return cases.stream().map(this::toCaseDTO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalCaseResultVO publishCaseResult(RagEvalCaseResultDTO dto) {
        if (dto == null || dto.getRunId() == null || dto.getCaseId() == null) {
            throw new BusinessException("评估结果必须包含runId和caseId");
        }
        requireRun(dto.getRunId());
        RagEvalCase evalCase = caseMapper.selectById(dto.getCaseId());
        if (evalCase == null) {
            throw new BusinessException("评估样例不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        RagEvalCaseResult result = resultMapper.selectOne(new QueryWrapper<RagEvalCaseResult>()
                .eq("run_id", dto.getRunId())
                .eq("case_id", dto.getCaseId()));
        if (result == null) {
            result = new RagEvalCaseResult();
            result.setRunId(dto.getRunId());
            result.setCaseId(dto.getCaseId());
            result.setCreateTime(now);
        }
        result.setTraceId(dto.getTraceId());
        result.setAnswer(dto.getAnswer());
        result.setMetrics(dto.getMetrics());
        result.setPassFlag(dto.getPassFlag());
        result.setLatencyMs(dto.getLatencyMs());
        result.setTokenUsage(dto.getTokenUsage());
        result.setRouteDecision(dto.getRouteDecision());
        result.setSelectedKnowledgeBaseIds(dto.getSelectedKnowledgeBaseIds());
        result.setRetrievedChunkIds(dto.getRetrievedChunkIds());
        result.setFinalChunkIds(dto.getFinalChunkIds());
        result.setErrorMessage(dto.getErrorMessage());
        result.setReviewStatus(StringUtils.hasText(dto.getReviewStatus()) ? dto.getReviewStatus() : "PENDING");
        result.setUpdateTime(now);
        if (result.getId() == null) {
            resultMapper.insert(result);
        } else {
            resultMapper.updateById(result);
        }
        return RagEvalConverters.resultVO(result, evalCase);
    }

    @Override
    public void completeRun(Long runId, RagEvalRunFinishDTO dto) {
        finishRun(runId, RagEvaluationConstants.RUN_COMPLETED, dto);
    }

    @Override
    public void failRun(Long runId, RagEvalRunFinishDTO dto) {
        finishRun(runId, RagEvaluationConstants.RUN_FAILED, dto);
    }

    @Override
    public PageResult<RagEvalRunVO> pageRuns(RagEvalPageQueryDTO queryDTO) {
        Page<RagEvalRun> page = Page.of(pageNo(queryDTO), pageSize(queryDTO));
        QueryWrapper<RagEvalRun> wrapper = new QueryWrapper<>();
        if (queryDTO.getDatasetId() != null) {
            wrapper.eq("dataset_id", queryDTO.getDatasetId());
        }
        if (StringUtils.hasText(queryDTO.getStatus())) {
            wrapper.eq("status", queryDTO.getStatus());
        }
        wrapper.orderByDesc("create_time");
        Page<RagEvalRun> result = runMapper.selectPage(page, wrapper);
        return pageResult(result.getTotal(), result.getRecords().stream().map(RagEvalConverters::runVO).toList());
    }

    @Override
    public PageResult<RagEvalCaseResultVO> pageResults(RagEvalPageQueryDTO queryDTO) {
        Page<RagEvalCaseResult> page = Page.of(pageNo(queryDTO), pageSize(queryDTO));
        QueryWrapper<RagEvalCaseResult> wrapper = new QueryWrapper<>();
        if (queryDTO.getRunId() != null) {
            wrapper.eq("run_id", queryDTO.getRunId());
        }
        wrapper.orderByAsc("case_id");
        Page<RagEvalCaseResult> result = resultMapper.selectPage(page, wrapper);
        List<RagEvalCaseResultVO> rows = result.getRecords().stream()
                .map(row -> RagEvalConverters.resultVO(row, caseMapper.selectById(row.getCaseId())))
                .toList();
        return pageResult(result.getTotal(), rows);
    }

    @Override
    public RagEvalRunComparisonVO compareRuns(Long baselineRunId, Long candidateRunId) {
        RagEvalRun baseline = requireRun(baselineRunId);
        RagEvalRun candidate = requireRun(candidateRunId);
        List<RagEvalCaseResult> baseResults = resultMapper.selectList(new QueryWrapper<RagEvalCaseResult>().eq("run_id", baselineRunId));
        List<RagEvalCaseResult> candidateResults = resultMapper.selectList(new QueryWrapper<RagEvalCaseResult>().eq("run_id", candidateRunId));
        List<Long> regressed = new ArrayList<>();
        List<Long> improved = new ArrayList<>();
        List<Long> routeChanged = new ArrayList<>();
        for (RagEvalCaseResult candidateResult : candidateResults) {
            RagEvalCaseResult baseResult = baseResults.stream()
                    .filter(item -> Objects.equals(item.getCaseId(), candidateResult.getCaseId()))
                    .findFirst()
                    .orElse(null);
            if (baseResult == null) {
                continue;
            }
            if (!Objects.equals(baseResult.getRouteDecision(), candidateResult.getRouteDecision())
                    || !jsonIdSet(baseResult.getSelectedKnowledgeBaseIds())
                    .equals(jsonIdSet(candidateResult.getSelectedKnowledgeBaseIds()))) {
                routeChanged.add(candidateResult.getCaseId());
            }
            if (Boolean.TRUE.equals(baseResult.getPassFlag()) && Boolean.FALSE.equals(candidateResult.getPassFlag())) {
                regressed.add(candidateResult.getCaseId());
            }
            if (Boolean.FALSE.equals(baseResult.getPassFlag()) && Boolean.TRUE.equals(candidateResult.getPassFlag())) {
                improved.add(candidateResult.getCaseId());
            }
        }
        String metricDeltas = "{\"baselineMetrics\":" + nullSafeJson(baseline.getAggregateMetrics())
                + ",\"candidateMetrics\":" + nullSafeJson(candidate.getAggregateMetrics()) + "}";
        return RagEvalRunComparisonVO.builder()
                .baseline(RagEvalConverters.runVO(baseline))
                .candidate(RagEvalConverters.runVO(candidate))
                .metricDeltas(metricDeltas)
                .regressedCaseIds(regressed)
                .improvedCaseIds(improved)
                .routeChangedCaseIds(routeChanged)
                .build();
    }

    private void finishRun(Long runId, String status, RagEvalRunFinishDTO dto) {
        RagEvalRun run = requireRun(runId);
        run.setStatus(status);
        if (dto != null) {
            run.setAggregateMetrics(dto.getAggregateMetrics());
            run.setThresholdResult(dto.getThresholdResult());
            if (StringUtils.hasText(dto.getEvaluatorConfigSnapshot())) {
                run.setEvaluatorConfigSnapshot(dto.getEvaluatorConfigSnapshot());
            }
            run.setErrorMessage(dto.getErrorMessage());
        }
        run.setFinishedAt(LocalDateTime.now());
        run.setUpdateTime(LocalDateTime.now());
        updateById(run);
    }

    private RagEvalRun requireRun(Long runId) {
        RagEvalRun run = getById(runId);
        if (run == null) {
            throw new BusinessException("评估运行不存在");
        }
        return run;
    }

    private String resolvePromptSnapshot(String requestedSnapshot) {
        if (StringUtils.hasText(requestedSnapshot)) {
            return requestedSnapshot;
        }
        SystemPrompt activePrompt = systemPromptService.query()
                .eq("status", 1)
                .one();
        if (activePrompt == null || !StringUtils.hasText(activePrompt.getContent())) {
            throw new BusinessException("没有可用于评估的启用Prompt");
        }
        return activePrompt.getContent();
    }

    private RagEvalCaseDTO toCaseDTO(RagEvalCase evalCase) {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setId(evalCase.getId());
        dto.setDatasetId(evalCase.getDatasetId());
        dto.setQuestion(evalCase.getQuestion());
        dto.setExpectedAnswer(evalCase.getExpectedAnswer());
        dto.setExpectedRoute(evalCase.getExpectedRoute());
        dto.setExpectedKnowledgeBaseIds(evalCase.getExpectedKnowledgeBaseIds());
        dto.setExpectedSourceDocIds(evalCase.getExpectedSourceDocIds());
        dto.setExpectedChunkIds(evalCase.getExpectedChunkIds());
        dto.setCategory(evalCase.getCategory());
        dto.setDifficulty(evalCase.getDifficulty());
        dto.setTags(evalCase.getTags());
        dto.setEnabled(evalCase.getEnabled());
        dto.setReviewStatus(evalCase.getReviewStatus());
        return dto;
    }

    private String nullSafeJson(String value) {
        return StringUtils.hasText(value) ? value : "{}";
    }

    private Set<String> jsonIdSet(String value) {
        if (!StringUtils.hasText(value)) {
            return Set.of();
        }
        try {
            JsonNode node = objectMapper.readTree(value);
            if (!node.isArray()) {
                return Set.of();
            }
            Set<String> ids = new LinkedHashSet<>();
            node.forEach(item -> ids.add(item.asText()));
            return ids;
        } catch (Exception ignored) {
            return Set.of();
        }
    }

    private int pageNo(RagEvalPageQueryDTO dto) {
        return dto == null || dto.getCurrentPage() == null ? 1 : dto.getCurrentPage();
    }

    private int pageSize(RagEvalPageQueryDTO dto) {
        return dto == null || dto.getPageSize() == null ? 10 : dto.getPageSize();
    }

    private <T> PageResult<T> pageResult(Long total, List<T> rows) {
        PageResult<T> result = new PageResult<>();
        result.setTotalCount(total);
        result.setResults(new ArrayList<>(rows));
        return result;
    }
}
