package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.dto.RagEvalPageQueryDTO;
import com.smartticket.entity.RagTrace;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.RagTraceMapper;
import com.smartticket.properties.RagEvaluationProperties;
import com.smartticket.result.PageResult;
import com.smartticket.service.IRagTraceService;
import com.smartticket.vo.RagTraceVO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class RagTraceServiceImpl extends ServiceImpl<RagTraceMapper, RagTrace> implements IRagTraceService {

    @Resource
    private RagTraceMapper traceMapper;
    @Resource
    private RagEvaluationProperties properties;

    @Override
    public RagTraceVO getTrace(Long id) {
        RagTrace trace = getById(id);
        if (trace == null) {
            throw new BusinessException("RAG Trace不存在");
        }
        return RagEvalConverters.traceVO(trace);
    }

    @Override
    public PageResult<RagTraceVO> pageTraces(RagEvalPageQueryDTO queryDTO) {
        Page<RagTrace> page = Page.of(pageNo(queryDTO), pageSize(queryDTO));
        QueryWrapper<RagTrace> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(queryDTO.getStatus())) {
            wrapper.eq("trace_type", queryDTO.getStatus());
        }
        wrapper.orderByDesc("create_time");
        Page<RagTrace> result = traceMapper.selectPage(page, wrapper);
        return pageResult(result.getTotal(), result.getRecords().stream().map(RagEvalConverters::traceVO).toList());
    }

    @Override
    public void cleanupExpiredOnlineTraces() {
        int retentionDays = properties.getTrace().getRetentionDays();
        if (retentionDays <= 0) {
            return;
        }
        traceMapper.deleteExpiredOnlineTraces(LocalDateTime.now().minusDays(retentionDays));
    }

    @Override
    public void linkFeedback(String sessionId, Integer messageIndex, String feedback) {
        if (!StringUtils.hasText(sessionId) || messageIndex == null) {
            return;
        }
        update(new UpdateWrapper<RagTrace>()
                .eq("session_id", sessionId)
                .eq("message_index", messageIndex)
                .set("feedback", feedback));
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
