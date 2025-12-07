package com.smartticket.dto;

import lombok.Data;

@Data
public class SessionPageQueryDTO {

    private Integer pageSize;
    private Integer currentPage;
}
