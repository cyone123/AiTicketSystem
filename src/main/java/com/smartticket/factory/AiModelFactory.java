package com.smartticket.factory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.smartticket.entity.ModelConfig;
import com.smartticket.mapper.ModelConfigMapper;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import dev.langchain4j.http.client.spring.restclient.SpringRestClientBuilder;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
public class AiModelFactory {

    @Resource
    private ModelConfigMapper modelConfigMapper;
    @Resource
    private OpenAiStreamingChatModel openAiStreamingChatModel;

    private final Map<String, StreamingChatModel> modelMap = new HashMap<>();

    @PostConstruct
    public void initFromDB(){
        modelMap.put("default", openAiStreamingChatModel);
        modelConfigMapper.selectList(Wrappers.query(ModelConfig.class).eq("status", 1)).forEach(this::addModel);
    }

    public void addModel(ModelConfig modelConfig){

        StreamingChatModel streamingChatModel = null;

        switch (modelConfig.getType()){
            case "openai":
                streamingChatModel = OpenAiStreamingChatModel.builder()
                        .apiKey(modelConfig.getApiKey())
                        .modelName(modelConfig.getModelName())
                        .baseUrl(modelConfig.getBaseUrl())
                        .httpClientBuilder(new SpringRestClientBuilder().connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60)))
                        .build();
                break;
        }
        modelMap.put(modelConfig.getModelId(), streamingChatModel);
    }

    public StreamingChatModel getModel(String modelId){
        StreamingChatModel model = modelMap.get(modelId);
        if (model == null) {
            throw new IllegalArgumentException("model not found: " + modelId);
        }
        return model;
    }

    public void removeModel(String modelId){
        modelMap.remove(modelId);
    }


}
