package com.smartticket.vo;


import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ModelDetailVO {
    private Integer id;
    private String type;
    private String modelId;
    private String baseUrl;
    private String apiKey;
    private String modelName;
    private LocalDateTime createTime;
    private Integer status;
}
