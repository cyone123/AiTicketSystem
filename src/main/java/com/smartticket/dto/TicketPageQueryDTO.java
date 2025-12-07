package com.smartticket.dto;

import lombok.Data;

@Data
public class TicketPageQueryDTO {

    private int pageSize;
    private int currentPage;
    private Long userId;
    private Integer status;
    private String searchQuery;

}
