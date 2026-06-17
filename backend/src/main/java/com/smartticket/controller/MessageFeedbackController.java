package com.smartticket.controller;

import com.smartticket.dto.MessageFeedbackDTO;
import com.smartticket.entity.MessageFeedback;
import com.smartticket.result.Result;
import com.smartticket.service.impl.MessageFeedbackServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "用户反馈ai消息接口")
public class MessageFeedbackController {

    @Resource
    private MessageFeedbackServiceImpl messageFeedbackService;

    @Operation(summary = "反馈")
    @GetMapping("/messageFeedback")
    public Result messageFeedback(Long userId, String sessionId, int messageIndex, String feedback){
        messageFeedbackService.feedback(userId, sessionId, messageIndex, feedback);
        return Result.success();
    }


}
