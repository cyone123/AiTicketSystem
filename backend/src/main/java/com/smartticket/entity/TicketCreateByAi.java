package com.smartticket.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
public class TicketCreateByAi {

    private String title;

    private String content;

    private LocalDateTime createTime;
}
