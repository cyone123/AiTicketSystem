package com.smartticket.factory;

import com.smartticket.ai.service.MainAiService;
import com.smartticket.ai.service.impl.MainAiServiceImpl;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.rag.RetrievalAugmentor;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.HashMap;

@Service
public class AiServiceFactory {

    @Resource
    private AiModelFactory aiModelFactory;
    @Resource
    private ChatMemoryProvider chatMemoryProvider;
    @Resource
    private RetrievalAugmentor retrievalAugmentor;
    @Resource
    private RetrievalAugmentor webSearchRetrievalAugmentor;
    @Resource
    private AiMessagePointcut aiMessagePointcut;

    private final HashMap<String, MainAiService> aiServiceMap = new HashMap<>();
    private final HashMap<String, MainAiService> webSearchAiServiceMap = new HashMap<>();

    public MainAiService createService(String modelId, boolean isWebSearch){
        StreamingChatModel model = aiModelFactory.getModel(modelId);
        if (model == null) {
            throw new IllegalArgumentException("模型未启用：" + modelId);
        }
        MainAiServiceImpl aiService = MainAiServiceImpl.builder()
                .model(model)
                .aiMessagePointcut(aiMessagePointcut)
                .chatMemoryProvider(chatMemoryProvider)
                .retrievalAugmentor(isWebSearch?webSearchRetrievalAugmentor:retrievalAugmentor)
                .build();
        if (isWebSearch) {
            webSearchAiServiceMap.put(modelId, aiService);
        } else {
            aiServiceMap.put(modelId, aiService);
        }
        return aiService;
    }

    public MainAiService getAiService(String modelId, boolean isWebSearch){
        MainAiService aiService = null;
        if (isWebSearch) {
            aiService = webSearchAiServiceMap.get(modelId);
        } else {
            aiService = aiServiceMap.get(modelId);
        }
        if (aiService == null) {
            aiService = createService(modelId, isWebSearch);
        }
        return aiService;
    }

    public void removeAiService(String modelId){
        aiServiceMap.remove(modelId);
        webSearchAiServiceMap.remove(modelId);
    }

}
