package com.smartticket.dto;

import lombok.Data;

@Data
public class ModelConfigDTO {
    private Integer id;
    private String type;
    private String modelId;
    private String baseUrl;
    private String apiKey;
    private String modelName;
    private Integer status;
}
