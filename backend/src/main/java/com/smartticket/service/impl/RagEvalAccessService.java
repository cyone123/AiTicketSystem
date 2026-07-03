package com.smartticket.service.impl;

import com.smartticket.context.BaseContext;
import com.smartticket.entity.User;
import com.smartticket.exception.BusinessException;
import com.smartticket.properties.RagEvaluationProperties;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class RagEvalAccessService {

    @Resource
    private UserServiceImpl userService;

    @Resource
    private RagEvaluationProperties properties;

    public void requireAdmin() {
        Long userId = BaseContext.getCurrentId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        User user = userService.getById(userId);
        if (user == null || !"admin".equals(user.getRole())) {
            throw new BusinessException("仅管理员可访问RAG评估功能");
        }
    }

    public void requireWorkerToken(String token) {
        if (!StringUtils.hasText(token) || !token.equals(properties.getWorker().getToken())) {
            throw new BusinessException("无效的RAG评估Worker凭证");
        }
    }
}
