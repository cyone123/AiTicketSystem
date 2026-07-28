package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.dto.RagEvalCaseDTO;
import com.smartticket.dto.RagEvalDatasetDTO;
import com.smartticket.dto.RagEvalPageQueryDTO;
import com.smartticket.dto.RagEvalPromoteTraceDTO;
import com.smartticket.entity.RagEvalDataset;
import com.smartticket.result.PageResult;
import com.smartticket.vo.RagEvalCaseVO;
import com.smartticket.vo.RagEvalDatasetVO;

public interface IRagEvalDatasetService extends IService<RagEvalDataset> {

    RagEvalDatasetVO createDataset(RagEvalDatasetDTO dto);

    RagEvalDatasetVO updateDataset(RagEvalDatasetDTO dto);

    PageResult<RagEvalDatasetVO> pageDatasets(RagEvalPageQueryDTO queryDTO);

    RagEvalCaseVO saveCase(RagEvalCaseDTO dto);

    PageResult<RagEvalCaseVO> pageCases(RagEvalPageQueryDTO queryDTO);

    void disableCase(Long caseId);

    RagEvalCaseVO promoteTrace(RagEvalPromoteTraceDTO dto);

    void markCasesReviewNeededBySourceDocument(Long sourceDocId);

    void markCasesReviewNeededByKnowledgeBase(Long knowledgeBaseId);
}
