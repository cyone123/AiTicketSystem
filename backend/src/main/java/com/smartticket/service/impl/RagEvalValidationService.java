package com.smartticket.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.dto.RagEvalCaseDTO;
import com.smartticket.dto.RagEvalDatasetDTO;
import com.smartticket.dto.RagEvalRunCreateDTO;
import com.smartticket.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Set;

@Service
public class RagEvalValidationService {

    private static final Set<String> ROUTES = Set.of(
            RagEvaluationConstants.ROUTE_LOCAL_KB,
            RagEvaluationConstants.ROUTE_WEB_SEARCH,
            RagEvaluationConstants.ROUTE_TICKET_ESCALATION,
            RagEvaluationConstants.ROUTE_REFUSE,
            RagEvaluationConstants.ROUTE_NO_ANSWER
    );

    private final ObjectMapper objectMapper = new ObjectMapper();

    public void validateDataset(RagEvalDatasetDTO dto) {
        if (dto == null || !StringUtils.hasText(dto.getName())) {
            throw new BusinessException("评估数据集名称不能为空");
        }
        if (dto.getVersion() != null && dto.getVersion() <= 0) {
            throw new BusinessException("评估数据集版本必须大于0");
        }
    }

    public void validateCase(RagEvalCaseDTO dto) {
        if (dto == null || dto.getDatasetId() == null) {
            throw new BusinessException("评估样例必须关联数据集");
        }
        if (!StringUtils.hasText(dto.getQuestion())) {
            throw new BusinessException("评估样例问题不能为空");
        }
        validateRoute(defaultRoute(dto.getExpectedRoute()));
        validateJsonArray(dto.getExpectedSourceDocIds(), "期望文档ID");
        validateJsonArray(dto.getExpectedChunkIds(), "期望Chunk ID");
    }

    public void validateRun(RagEvalRunCreateDTO dto) {
        if (dto == null || dto.getDatasetId() == null) {
            throw new BusinessException("评估运行必须指定数据集");
        }
        if (!StringUtils.hasText(dto.getModelId())) {
            throw new BusinessException("评估运行必须指定模型");
        }
        validateJsonObject(dto.getRetrievalConfigSnapshot(), "检索配置快照");
        validateJsonObject(dto.getEvaluatorConfigSnapshot(), "评估器配置快照");
    }

    public String defaultRoute(String route) {
        return StringUtils.hasText(route) ? route : RagEvaluationConstants.ROUTE_LOCAL_KB;
    }

    public void validateRoute(String route) {
        if (!ROUTES.contains(route)) {
            throw new BusinessException("未知的评估路由类型: " + route);
        }
    }

    private void validateJsonArray(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        try {
            if (!objectMapper.readTree(value).isArray()) {
                throw new BusinessException(fieldName + "必须是JSON数组");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(fieldName + "不是合法JSON");
        }
    }

    private void validateJsonObject(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        try {
            if (!objectMapper.readTree(value).isObject()) {
                throw new BusinessException(fieldName + "必须是JSON对象");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(fieldName + "不是合法JSON");
        }
    }
}
