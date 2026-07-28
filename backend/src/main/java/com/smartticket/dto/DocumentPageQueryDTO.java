package com.smartticket.dto;

import lombok.Data;

@Data
public class DocumentPageQueryDTO {

    private Long knowledgeBaseId;

    private Integer pageSize;
    private Integer currentPage;

}
