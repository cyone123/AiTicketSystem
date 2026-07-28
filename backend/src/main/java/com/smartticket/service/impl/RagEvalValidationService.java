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
            RagEvaluationConstants.ROUTE_TICKET_ESCALATION,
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
        int knowledgeBaseCount = validatePositiveLongJsonArray(
                dto.getExpectedKnowledgeBaseIds(), "期望知识库ID");
        String expectedRoute = defaultRoute(dto.getExpectedRoute());
        if (RagEvaluationConstants.ROUTE_LOCAL_KB.equals(expectedRoute)
                && StringUtils.hasText(dto.getExpectedKnowledgeBaseIds())
                && knowledgeBaseCount == 0) {
            throw new BusinessException("LOCAL_KB样例至少需要一个期望知识库");
        }
        if (!RagEvaluationConstants.ROUTE_LOCAL_KB.equals(expectedRoute)
                && knowledgeBaseCount > 0) {
            throw new BusinessException("非LOCAL_KB样例不能配置期望知识库");
        }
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

    private int validatePositiveLongJsonArray(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            return 0;
        }
        try {
            var node = objectMapper.readTree(value);
            if (!node.isArray()) {
                throw new BusinessException(fieldName + "必须是JSON数组");
            }
            for (var item : node) {
                if (!item.isIntegralNumber() || item.longValue() <= 0) {
                    throw new BusinessException(fieldName + "必须只包含正整数");
                }
            }
            return node.size();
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
