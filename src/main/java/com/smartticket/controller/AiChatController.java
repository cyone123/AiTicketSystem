package com.smartticket.controller;

import com.smartticket.ai.service.impl.MainAiServiceImpl;
import com.smartticket.entity.SystemPrompt;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.service.impl.SystemPromptServiceImpl;
import dev.langchain4j.rag.RetrievalAugmentor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@Slf4j
@Tag(name = "Ai对话接口")
public class AiChatController {

    @Resource
    private SystemPromptServiceImpl systemPromptService;
    @Resource
    private MainAiServiceImpl mainAiService;
    @Resource
    private RetrievalAugmentor webSearchRetrievalAugmentor;
    @Resource
    private RetrievalAugmentor retrievalAugmentor;
    @Resource
    private AiModelFactory aiModelFactory;

    @Operation(summary = "基本对话")
    @GetMapping("/chat")
    public Flux<String> chat(@RequestParam String memoryId, @RequestParam String userMessage, @RequestParam String modelId){
        mainAiService.setModel(aiModelFactory.getModel(modelId));
        mainAiService.setRetrievalAugmentor(retrievalAugmentor);
        SystemPrompt systemPrompt = systemPromptService.query().eq("status", 1).one();
        return mainAiService.chat(memoryId, userMessage, systemPrompt.getContent());
    }

    @Operation(summary = "联网搜索对话")
    @GetMapping("/chat/webSearch")
    public Flux<String> chatWithWebSearch(@RequestParam String memoryId, @RequestParam String userMessage, @RequestParam String modelId){
        mainAiService.setModel(aiModelFactory.getModel(modelId));
        mainAiService.setRetrievalAugmentor(webSearchRetrievalAugmentor);
        SystemPrompt systemPrompt = systemPromptService.query().eq("status", 1).one();
        return mainAiService.chat(memoryId, userMessage, systemPrompt.getContent());
    }
}
