package com.smartticket.dto;

import lombok.Data;

@Data
public class NewTicketDTO {

    private String title;

    private String content;

    private Integer userId;

}
