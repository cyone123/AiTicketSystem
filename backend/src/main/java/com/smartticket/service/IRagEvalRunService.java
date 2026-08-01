package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.dto.*;
import com.smartticket.entity.RagEvalRun;
import com.smartticket.result.PageResult;
import com.smartticket.vo.RagEvalCaseResultVO;
import com.smartticket.vo.RagEvalRunComparisonVO;
import com.smartticket.vo.RagEvalRunVO;

import java.util.List;

public interface IRagEvalRunService extends IService<RagEvalRun> {

    RagEvalRunVO createRun(RagEvalRunCreateDTO dto);

    RagEvalRunVO claimPendingRun(RagEvalWorkerClaimDTO dto);

    String executionPromptSnapshot(Long runId, String workerPromptSnapshot);

    List<RagEvalCaseDTO> enabledCases(Long runId);

    RagEvalCaseResultVO publishCaseResult(RagEvalCaseResultDTO dto);

    void completeRun(Long runId, RagEvalRunFinishDTO dto);

    void failRun(Long runId, RagEvalRunFinishDTO dto);

    PageResult<RagEvalRunVO> pageRuns(RagEvalPageQueryDTO queryDTO);

    PageResult<RagEvalCaseResultVO> pageResults(RagEvalPageQueryDTO queryDTO);

    RagEvalRunComparisonVO compareRuns(Long baselineRunId, Long candidateRunId);
}
