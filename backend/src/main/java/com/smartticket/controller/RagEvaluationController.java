package com.smartticket.controller;

import com.smartticket.ai.service.impl.MainAiServiceImpl;
import com.smartticket.dto.*;
import com.smartticket.entity.SystemPrompt;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.impl.*;
import com.smartticket.vo.*;
import dev.langchain4j.rag.RetrievalAugmentor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/rag-evaluation")
@Tag(name = "RAG评估接口")
public class RagEvaluationController {

    @Resource
    private RagEvalAccessService accessService;
    @Resource
    private RagEvalDatasetServiceImpl datasetService;
    @Resource
    private RagEvalChunkBrowseService chunkBrowseService;
    @Resource
    private RagEvalRunServiceImpl runService;
    @Resource
    private RagTraceServiceImpl traceService;
    @Resource
    private MainAiServiceImpl mainAiService;
    @Resource
    private SystemPromptServiceImpl systemPromptService;
    @Resource
    private RetrievalAugmentor retrievalAugmentor;

    @Operation(summary = "创建评估数据集")
    @PostMapping("/datasets")
    public Result<RagEvalDatasetVO> createDataset(@RequestBody RagEvalDatasetDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.createDataset(dto));
    }

    @Operation(summary = "更新评估数据集")
    @PutMapping("/datasets")
    public Result<RagEvalDatasetVO> updateDataset(@RequestBody RagEvalDatasetDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.updateDataset(dto));
    }

    @Operation(summary = "分页查询评估数据集")
    @PostMapping("/datasets/page")
    public Result<PageResult<RagEvalDatasetVO>> pageDatasets(@RequestBody RagEvalPageQueryDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.pageDatasets(dto));
    }

    @Operation(summary = "保存评估样例")
    @PostMapping("/cases")
    public Result<RagEvalCaseVO> saveCase(@RequestBody RagEvalCaseDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.saveCase(dto));
    }

    @Operation(summary = "分页查询评估样例")
    @PostMapping("/cases/page")
    public Result<PageResult<RagEvalCaseVO>> pageCases(@RequestBody RagEvalPageQueryDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.pageCases(dto));
    }

    @Operation(summary = "禁用评估样例")
    @PutMapping("/cases/{caseId}/disable")
    public Result<Void> disableCase(@PathVariable Long caseId) {
        accessService.requireAdmin();
        datasetService.disableCase(caseId);
        return Result.success();
    }

    @Operation(summary = "列出可选择的知识库文档")
    @GetMapping("/documents")
    public Result<List<RagEvalDocumentOptionVO>> listDocuments() {
        accessService.requireAdmin();
        return Result.success(chunkBrowseService.listDocuments());
    }

    @Operation(summary = "列出文档当前版本的Chunk")
    @GetMapping("/documents/{documentId}/chunks")
    public Result<List<RagEvalChunkOptionVO>> listDocumentChunks(@PathVariable Long documentId) {
        accessService.requireAdmin();
        return Result.success(chunkBrowseService.listChunks(documentId));
    }

    @Operation(summary = "从Trace提升为评估样例草稿")
    @PostMapping("/cases/promote-trace")
    public Result<RagEvalCaseVO> promoteTrace(@RequestBody RagEvalPromoteTraceDTO dto) {
        accessService.requireAdmin();
        return Result.success(datasetService.promoteTrace(dto));
    }

    @Operation(summary = "创建评估运行")
    @PostMapping("/runs")
    public Result<RagEvalRunVO> createRun(@RequestBody RagEvalRunCreateDTO dto) {
        accessService.requireAdmin();
        return Result.success(runService.createRun(dto));
    }

    @Operation(summary = "分页查询评估运行")
    @PostMapping("/runs/page")
    public Result<PageResult<RagEvalRunVO>> pageRuns(@RequestBody RagEvalPageQueryDTO dto) {
        accessService.requireAdmin();
        return Result.success(runService.pageRuns(dto));
    }

    @Operation(summary = "分页查询评估结果")
    @PostMapping("/results/page")
    public Result<PageResult<RagEvalCaseResultVO>> pageResults(@RequestBody RagEvalPageQueryDTO dto) {
        accessService.requireAdmin();
        return Result.success(runService.pageResults(dto));
    }

    @Operation(summary = "对比评估运行")
    @GetMapping("/runs/compare")
    public Result<RagEvalRunComparisonVO> compareRuns(@RequestParam Long baselineRunId,
                                                       @RequestParam Long candidateRunId) {
        accessService.requireAdmin();
        return Result.success(runService.compareRuns(baselineRunId, candidateRunId));
    }

    @Operation(summary = "查询RAG Trace")
    @GetMapping("/traces/{traceId}")
    public Result<RagTraceVO> getTrace(@PathVariable Long traceId) {
        accessService.requireAdmin();
        return Result.success(traceService.getTrace(traceId));
    }

    @Operation(summary = "分页查询RAG Trace")
    @PostMapping("/traces/page")
    public Result<PageResult<RagTraceVO>> pageTraces(@RequestBody RagEvalPageQueryDTO dto) {
        accessService.requireAdmin();
        return Result.success(traceService.pageTraces(dto));
    }

    @Operation(summary = "管理员结构化评测单条问题")
    @PostMapping("/evaluate")
    public Result<RagEvalStructuredResponseVO> evaluate(@RequestBody RagEvalEvaluateDTO dto) {
        accessService.requireAdmin();
        return Result.success(evaluateInternal(dto));
    }

    @Operation(summary = "Worker领取评估运行")
    @PostMapping("/worker/runs/claim")
    public Result<RagEvalRunVO> workerClaim(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                            @RequestBody RagEvalWorkerClaimDTO dto) {
        accessService.requireWorkerToken(token);
        return Result.success(runService.claimPendingRun(dto));
    }

    @Operation(summary = "Worker加载运行样例")
    @GetMapping("/worker/runs/{runId}/cases")
    public Result<List<RagEvalCaseDTO>> workerCases(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                                    @PathVariable Long runId) {
        accessService.requireWorkerToken(token);
        return Result.success(runService.enabledCases(runId));
    }

    @Operation(summary = "Worker结构化评测单条问题")
    @PostMapping("/worker/evaluate")
    public Result<RagEvalStructuredResponseVO> workerEvaluate(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                                              @RequestBody RagEvalEvaluateDTO dto) {
        accessService.requireWorkerToken(token);
        String frozenPrompt = runService.executionPromptSnapshot(dto.getRunId(), dto.getSystemPrompt());
        return Result.success(evaluateInternal(dto, frozenPrompt));
    }

    @Operation(summary = "Worker发布单条结果")
    @PostMapping("/worker/results")
    public Result<RagEvalCaseResultVO> workerResult(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                                    @RequestBody RagEvalCaseResultDTO dto) {
        accessService.requireWorkerToken(token);
        return Result.success(runService.publishCaseResult(dto));
    }

    @Operation(summary = "Worker完成运行")
    @PutMapping("/worker/runs/{runId}/complete")
    public Result<Void> workerComplete(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                       @PathVariable Long runId,
                                       @RequestBody RagEvalRunFinishDTO dto) {
        accessService.requireWorkerToken(token);
        runService.completeRun(runId, dto);
        return Result.success();
    }

    @Operation(summary = "Worker标记运行失败")
    @PutMapping("/worker/runs/{runId}/fail")
    public Result<Void> workerFail(@RequestHeader("X-RAG-EVAL-WORKER-TOKEN") String token,
                                   @PathVariable Long runId,
                                   @RequestBody RagEvalRunFinishDTO dto) {
        accessService.requireWorkerToken(token);
        runService.failRun(runId, dto);
        return Result.success();
    }

    private RagEvalStructuredResponseVO evaluateInternal(RagEvalEvaluateDTO dto) {
        SystemPrompt activePrompt = systemPromptService.query().eq("status", 1).one();
        String prompt = dto.getSystemPrompt() == null ? activePrompt.getContent() : dto.getSystemPrompt();
        return evaluateInternal(dto, prompt);
    }

    private RagEvalStructuredResponseVO evaluateInternal(RagEvalEvaluateDTO dto, String systemPrompt) {
        return mainAiService.evaluateStructured(dto.getQuestion(), systemPrompt, dto.getModelId(), retrievalAugmentor);
    }
}
