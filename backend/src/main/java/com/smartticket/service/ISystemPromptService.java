package com.smartticket.service;

import com.smartticket.entity.SystemPrompt;

public interface ISystemPromptService {

    void addOrUpdate(SystemPrompt systemPrompt);

    void enableOrNot(Integer id, Integer status);
}
