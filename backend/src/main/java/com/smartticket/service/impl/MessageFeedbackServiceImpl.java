package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.entity.MessageFeedback;
import com.smartticket.mapper.MessageFeedbackMapper;
import com.smartticket.service.IMessageFeedbackService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class MessageFeedbackServiceImpl extends ServiceImpl<MessageFeedbackMapper, MessageFeedback> implements IMessageFeedbackService {

    @Resource
    private RagTraceServiceImpl ragTraceService;

    @Override
    public void feedback(Long userId, String sessionId, int messageIndex, String feedback) {
        this.update(new UpdateWrapper<MessageFeedback>()
                    .eq("user_id", userId)
                    .eq("session_id",sessionId)
                    .eq("message_index", messageIndex)
                    .set("feedback", feedback));
        ragTraceService.linkFeedback(sessionId, messageIndex, feedback);
    }

    @Override
    public Map<Integer, String> getMessageFeedbackMapByMemoryId(Long userId, String sessionId){
        List<MessageFeedback> messageFeedbacks = this.query().eq("user_id", userId).eq("session_id", sessionId).list();
        return messageFeedbacks.stream().collect(Collectors.toMap(MessageFeedback::getMessageIndex, MessageFeedback::getFeedback));
    }

}
