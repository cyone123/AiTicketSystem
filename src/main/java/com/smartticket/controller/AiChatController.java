package com.smartticket.controller;

import com.smartticket.ai.service.impl.MainAiServiceImpl;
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
    private MainAiServiceImpl mainAiServiceImpl;


    @Operation(summary = "基本对话")
    @GetMapping("/chat")
    public Flux<String> chat(@RequestParam String memoryId, @RequestParam String userMessage, @RequestParam String modelId){
        return mainAiServiceImpl.chat(memoryId, userMessage, modelId);
    }

}
