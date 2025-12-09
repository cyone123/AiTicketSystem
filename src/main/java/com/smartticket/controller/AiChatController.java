package com.smartticket.controller;

import com.smartticket.ai.service.MainAiService;
import com.smartticket.factory.AiServiceFactory;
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
    private AiServiceFactory aiServiceFactory;

    @Operation(summary = "基本对话")
    @GetMapping("/chat")
    public Flux<String> chat(@RequestParam String memoryId, @RequestParam String userMessage, @RequestParam String modelId){
        MainAiService aiService = aiServiceFactory.getAiService(modelId, false);
        return aiService.chat(memoryId, userMessage);
    }

    @Operation(summary = "联网搜索对话")
    @GetMapping("/chat/webSearch")
    public Flux<String> chatWithWebSearch(@RequestParam String memoryId, @RequestParam String userMessage, @RequestParam String modelId){
        MainAiService aiService = aiServiceFactory.getAiService(modelId, true);
        return aiService.chat(memoryId, userMessage);
    }
}
