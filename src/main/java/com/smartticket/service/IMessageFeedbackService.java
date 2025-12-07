package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.dto.MessageFeedbackDTO;
import com.smartticket.entity.MessageFeedback;

import java.util.Map;

public interface IMessageFeedbackService extends IService<MessageFeedback> {
    void feedback(Long userId, String sessionId, int messageIndex, String feedback);

    Map<Integer, String> getMessageFeedbackMapByMemoryId(Long userId, String sessionId);
}
