package com.smartticket.factory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.smartticket.dto.ModelConfigDTO;
import com.smartticket.entity.ModelConfig;
import com.smartticket.mapper.ModelConfigMapper;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import dev.langchain4j.http.client.spring.restclient.SpringRestClientBuilder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
public class AiModelFactory {

    @Resource
    private ModelConfigMapper modelConfigMapper;

    private final Map<String, StreamingChatModel> modelMap = new HashMap<>();

    @PostConstruct
    public void initFromDB(){
        modelConfigMapper.selectList(Wrappers.emptyWrapper()).forEach( modelConfig -> {
            ModelConfigDTO modelConfigDTO = new ModelConfigDTO();
            BeanUtils.copyProperties(modelConfig,modelConfigDTO);
            addModel(modelConfigDTO);
        });
    }

    public void addModel(ModelConfigDTO modelConfigDTO){

        StreamingChatModel streamingChatModel = null;

        switch (modelConfigDTO.getType()){
            case "openai":
                streamingChatModel = OpenAiStreamingChatModel.builder()
                        .apiKey(modelConfigDTO.getApiKey())
                        .modelName(modelConfigDTO.getModelName())
                        .baseUrl(modelConfigDTO.getBaseUrl())
                        .httpClientBuilder(new SpringRestClientBuilder().connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60)))
                        .build();
                break;
        }
        modelMap.put(modelConfigDTO.getModelId(), streamingChatModel);
    }

    public StreamingChatModel getModel(String modelId){
        StreamingChatModel model = modelMap.get(modelId);
        if (model == null) {
            throw new IllegalArgumentException("model not found" + modelId);
        }
        return model;
    }

    public void removeModel(String modelId){
        modelMap.remove(modelId);
    }

    public void saveModelConfigToDB(ModelConfigDTO modelConfigDTO){
        ModelConfig modelConfig = new ModelConfig();
        BeanUtils.copyProperties(modelConfigDTO, modelConfig);
        modelConfig.setCreateTime(LocalDateTime.now());
        modelConfigMapper.insert(modelConfig);
    }

}
