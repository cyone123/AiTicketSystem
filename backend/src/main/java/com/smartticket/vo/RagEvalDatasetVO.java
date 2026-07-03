package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class RagEvalDatasetVO {

    private Long id;
    private String name;
    private String description;
    private Integer version;
    private String status;
    private Long ownerId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long caseCount;
    private Long enabledCaseCount;
}
