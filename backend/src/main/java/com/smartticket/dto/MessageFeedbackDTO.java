package com.smartticket.dto;

import lombok.Data;

@Data
public class MessageFeedbackDTO {

    private Long userId;
    private String sessionId;
    private int messageIndex;
    private String feedback;
}
