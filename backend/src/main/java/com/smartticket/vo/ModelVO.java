package com.smartticket.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
@AllArgsConstructor
public class ModelVO {

    public ModelVO(){
    }

    private Integer id;
    private String modelId;
    private String modelName;
    private String type;
    private LocalDateTime createTime;
    private Integer status;
}
