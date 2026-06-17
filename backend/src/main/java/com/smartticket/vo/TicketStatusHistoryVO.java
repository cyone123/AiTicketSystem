package com.smartticket.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
public class TicketStatusHistoryVO implements Serializable {

    private Long id;

    private Long ticketId;

    private Integer fromStatus;

    private Integer toStatus;

    private String action;

    private Long operatorId;

    private String operatorRole;

    private Long assigneeId;

    private String reason;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
