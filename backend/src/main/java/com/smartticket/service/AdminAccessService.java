package com.smartticket.service;

import com.smartticket.context.BaseContext;
import com.smartticket.entity.User;
import com.smartticket.exception.BusinessException;
import com.smartticket.service.impl.UserServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class AdminAccessService {

    @Resource
    private UserServiceImpl userService;

    public void requireAdmin() {
        Long userId = BaseContext.getCurrentId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        User user = userService.getById(userId);
        if (user == null || !"admin".equals(user.getRole())) {
            throw new BusinessException("仅管理员可管理知识库");
        }
    }
}
