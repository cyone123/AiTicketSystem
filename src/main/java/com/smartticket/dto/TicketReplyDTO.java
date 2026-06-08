package com.smartticket.dto;

import lombok.Data;

@Data
public class TicketReplyDTO {

    private Long ticketId;
    private String replyContent;
    private String reason;
    private Long replyUserId;
}
