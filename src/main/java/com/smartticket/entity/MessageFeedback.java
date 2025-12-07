package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
@TableName("message_feedback")
public class MessageFeedback {

    private Long id;
    private String sessionId;
    private Long userId;
    private int messageIndex;
    private String Feedback;

}
