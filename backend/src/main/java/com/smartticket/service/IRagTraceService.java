package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.entity.RagTrace;
import com.smartticket.result.PageResult;
import com.smartticket.dto.RagEvalPageQueryDTO;
import com.smartticket.vo.RagTraceVO;

public interface IRagTraceService extends IService<RagTrace> {

    RagTraceVO getTrace(Long id);

    PageResult<RagTraceVO> pageTraces(RagEvalPageQueryDTO queryDTO);

    void cleanupExpiredOnlineTraces();

    void linkFeedback(String sessionId, Integer messageIndex, String feedback);
}
