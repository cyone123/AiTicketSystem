package com.smartticket.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@ConfigurationProperties(prefix = "langchain4j.open-ai.streaming-chat-model")
@Component
@Data
public class DefaultModelProperties {
    private String apiKey;
    private String modelName;
    private String baseUrl;
}
