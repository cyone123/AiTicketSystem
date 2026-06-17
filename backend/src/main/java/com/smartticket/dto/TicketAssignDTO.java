package com.smartticket.dto;

import lombok.Data;

@Data
public class TicketAssignDTO {

    private Long assigneeId;

    private String reason;
}
