package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.entity.SystemPrompt;
import com.smartticket.mapper.SystemPromptMapper;
import com.smartticket.service.ISystemPromptService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class SystemPromptServiceImpl extends ServiceImpl<SystemPromptMapper, SystemPrompt> implements ISystemPromptService {

    @Resource
    private SystemPromptMapper systemPromptMapper;

    @Override
    public void addOrUpdate(SystemPrompt systemPrompt) {
        if (systemPrompt.getId() == null) {
            this.save(systemPrompt);
        } else {
            systemPromptMapper.updatePrompt(systemPrompt);
        }
    }

    @Override
    public void enableOrNot(Integer id, Integer status) {
        if (status != 0 && status != 1) {
            throw new IllegalArgumentException("参数status不合法:" + status);
        }
        // 1. 全部关掉
        this.update(new LambdaUpdateWrapper<SystemPrompt>()
                .eq(SystemPrompt::getStatus, 1)
                .set(SystemPrompt::getStatus, 0));
        // 2. 如果是要开启，再把当前行置 1
        if (status == 1) {
            this.update(new LambdaUpdateWrapper<SystemPrompt>()
                    .set(SystemPrompt::getStatus, 1)
                    .eq(SystemPrompt::getId, id));
        }
    }
}
