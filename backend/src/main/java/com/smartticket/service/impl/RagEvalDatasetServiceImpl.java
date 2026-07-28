package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.context.BaseContext;
import com.smartticket.dto.*;
import com.smartticket.entity.RagEvalCase;
import com.smartticket.entity.RagEvalDataset;
import com.smartticket.entity.RagTrace;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.RagEvalCaseMapper;
import com.smartticket.mapper.RagEvalDatasetMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.result.PageResult;
import com.smartticket.service.IRagEvalDatasetService;
import com.smartticket.vo.RagEvalCaseVO;
import com.smartticket.vo.RagEvalDatasetVO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class RagEvalDatasetServiceImpl extends ServiceImpl<RagEvalDatasetMapper, RagEvalDataset>
        implements IRagEvalDatasetService {

    @Resource
    private RagEvalCaseMapper caseMapper;
    @Resource
    private RagEvalDatasetMapper datasetMapper;
    @Resource
    private RagTraceServiceImpl traceService;
    @Resource
    private RagEvalValidationService validationService;
    @Resource
    private SourceDocumentMapper sourceDocumentMapper;

    @Override
    public RagEvalDatasetVO createDataset(RagEvalDatasetDTO dto) {
        validationService.validateDataset(dto);
        LocalDateTime now = LocalDateTime.now();
        RagEvalDataset dataset = new RagEvalDataset();
        dataset.setName(dto.getName().trim());
        dataset.setDescription(dto.getDescription());
        dataset.setVersion(dto.getVersion() == null ? 1 : dto.getVersion());
        dataset.setStatus(StringUtils.hasText(dto.getStatus()) ? dto.getStatus() : RagEvaluationConstants.DATASET_ACTIVE);
        dataset.setOwnerId(BaseContext.getCurrentId());
        dataset.setCreateTime(now);
        dataset.setUpdateTime(now);
        save(dataset);
        return toDatasetVO(dataset);
    }

    @Override
    public RagEvalDatasetVO updateDataset(RagEvalDatasetDTO dto) {
        validationService.validateDataset(dto);
        if (dto.getId() == null) {
            throw new BusinessException("评估数据集ID不能为空");
        }
        RagEvalDataset dataset = getById(dto.getId());
        if (dataset == null) {
            throw new BusinessException("评估数据集不存在");
        }
        dataset.setName(dto.getName().trim());
        dataset.setDescription(dto.getDescription());
        if (dto.getStatus() != null) {
            dataset.setStatus(dto.getStatus());
        }
        dataset.setUpdateTime(LocalDateTime.now());
        updateById(dataset);
        return toDatasetVO(dataset);
    }

    @Override
    public PageResult<RagEvalDatasetVO> pageDatasets(RagEvalPageQueryDTO queryDTO) {
        Page<RagEvalDataset> page = Page.of(pageNo(queryDTO), pageSize(queryDTO));
        QueryWrapper<RagEvalDataset> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(queryDTO.getStatus())) {
            wrapper.eq("status", queryDTO.getStatus());
        }
        wrapper.orderByDesc("update_time");
        Page<RagEvalDataset> result = datasetMapper.selectPage(page, wrapper);
        List<RagEvalDatasetVO> rows = result.getRecords().stream().map(this::toDatasetVO).toList();
        return pageResult(result.getTotal(), rows);
    }

    @Override
    public RagEvalCaseVO saveCase(RagEvalCaseDTO dto) {
        validationService.validateCase(dto);
        if (getById(dto.getDatasetId()) == null) {
            throw new BusinessException("评估数据集不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        RagEvalCase evalCase = dto.getId() == null ? new RagEvalCase() : caseMapper.selectById(dto.getId());
        if (evalCase == null) {
            throw new BusinessException("评估样例不存在");
        }
        evalCase.setDatasetId(dto.getDatasetId());
        evalCase.setQuestion(dto.getQuestion());
        evalCase.setExpectedAnswer(dto.getExpectedAnswer());
        evalCase.setExpectedRoute(validationService.defaultRoute(dto.getExpectedRoute()));
        evalCase.setExpectedKnowledgeBaseIds(dto.getExpectedKnowledgeBaseIds());
        evalCase.setExpectedSourceDocIds(dto.getExpectedSourceDocIds());
        evalCase.setExpectedChunkIds(dto.getExpectedChunkIds());
        evalCase.setCategory(dto.getCategory());
        evalCase.setDifficulty(dto.getDifficulty());
        evalCase.setTags(dto.getTags());
        evalCase.setEnabled(dto.getEnabled() == null || dto.getEnabled());
        evalCase.setReviewStatus(StringUtils.hasText(dto.getReviewStatus()) ? dto.getReviewStatus() : RagEvaluationConstants.CASE_READY);
        evalCase.setUpdateTime(now);
        if (evalCase.getId() == null) {
            evalCase.setCreateTime(now);
            caseMapper.insert(evalCase);
        } else {
            caseMapper.updateById(evalCase);
        }
        return RagEvalConverters.caseVO(evalCase);
    }

    @Override
    public PageResult<RagEvalCaseVO> pageCases(RagEvalPageQueryDTO queryDTO) {
        Page<RagEvalCase> page = Page.of(pageNo(queryDTO), pageSize(queryDTO));
        QueryWrapper<RagEvalCase> wrapper = new QueryWrapper<>();
        if (queryDTO.getDatasetId() != null) {
            wrapper.eq("dataset_id", queryDTO.getDatasetId());
        }
        if (StringUtils.hasText(queryDTO.getReviewStatus())) {
            wrapper.eq("review_status", queryDTO.getReviewStatus());
        }
        wrapper.orderByDesc("update_time");
        Page<RagEvalCase> result = caseMapper.selectPage(page, wrapper);
        return pageResult(result.getTotal(), result.getRecords().stream().map(RagEvalConverters::caseVO).toList());
    }

    @Override
    public void disableCase(Long caseId) {
        RagEvalCase evalCase = caseMapper.selectById(caseId);
        if (evalCase == null) {
            throw new BusinessException("评估样例不存在");
        }
        evalCase.setEnabled(false);
        evalCase.setUpdateTime(LocalDateTime.now());
        caseMapper.updateById(evalCase);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalCaseVO promoteTrace(RagEvalPromoteTraceDTO dto) {
        if (dto == null || dto.getTraceId() == null || dto.getDatasetId() == null) {
            throw new BusinessException("Trace和数据集不能为空");
        }
        RagTrace trace = traceService.getById(dto.getTraceId());
        if (trace == null) {
            throw new BusinessException("RAG Trace不存在");
        }
        RagEvalCaseDTO caseDTO = new RagEvalCaseDTO();
        caseDTO.setDatasetId(dto.getDatasetId());
        caseDTO.setQuestion(trace.getQuestion());
        caseDTO.setExpectedAnswer(dto.getExpectedAnswer());
        caseDTO.setExpectedRoute(validationService.defaultRoute(dto.getExpectedRoute()));
        caseDTO.setExpectedKnowledgeBaseIds(trace.getSelectedKnowledgeBaseIds());
        caseDTO.setExpectedChunkIds(trace.getFinalChunkIds());
        caseDTO.setCategory(dto.getCategory());
        caseDTO.setDifficulty(dto.getDifficulty());
        caseDTO.setTags(dto.getTags());
        caseDTO.setEnabled(false);
        caseDTO.setReviewStatus(RagEvaluationConstants.CASE_DRAFT);
        RagEvalCaseVO created = saveCase(caseDTO);
        trace.setEvaluationLinked(true);
        traceService.updateById(trace);
        return created;
    }

    @Override
    public void markCasesReviewNeededBySourceDocument(Long sourceDocId) {
        if (sourceDocId != null) {
            caseMapper.markReviewNeededBySourceDocument(sourceDocId.toString());
        }
    }

    @Override
    public void markCasesReviewNeededByKnowledgeBase(Long knowledgeBaseId) {
        if (knowledgeBaseId != null) {
            caseMapper.markReviewNeededByKnowledgeBase(knowledgeBaseId.toString());
            sourceDocumentMapper.selectList(new QueryWrapper<SourceDocument>()
                            .select("id")
                            .eq("knowledge_base_id", knowledgeBaseId))
                    .forEach(document ->
                            caseMapper.markReviewNeededBySourceDocument(document.getId().toString()));
        }
    }

    private RagEvalDatasetVO toDatasetVO(RagEvalDataset dataset) {
        Long caseCount = datasetMapper.countCases(dataset.getId(), null);
        Long enabledCaseCount = datasetMapper.countCases(dataset.getId(), true);
        return RagEvalConverters.datasetVO(dataset, caseCount, enabledCaseCount);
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
