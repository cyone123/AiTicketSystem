package com.smartticket.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ModelConfig {
    private Integer id;
    private String type;
    private String modelId;
    private String baseUrl;
    private String apiKey;
    private String modelName;
    private LocalDateTime createTime;
    private Integer status;
}
