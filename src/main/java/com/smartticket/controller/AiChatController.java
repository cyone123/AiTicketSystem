package com.smartticket.controller;

import com.smartticket.ai.service.MainAiService;
import com.smartticket.ai.service.MainAiServiceImpl;
import com.smartticket.ai.service.WebSearchAiService;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import com.smartticket.context.BaseContext;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.model.output.TokenUsage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;


@RestController
@Slf4j
@Tag(name = "Ai对话接口")
public class AiChatController {

    /*@Resource
    private MainAiService mainAiService;*/
    @Resource
    private MainAiServiceImpl mainAiServiceImpl;

    @Resource
    private WebSearchAiService webSearchAiService;

    @Resource
    private AiMessagePointcut aiMessagePointcut;

    @Operation(summary = "基本对话")
    @GetMapping("/chat")
    public Flux<String> chat(@RequestParam String memoryId, @RequestParam String userMessage){
        InvocationParameters invocationParameters = new InvocationParameters();
        invocationParameters.put("userId", BaseContext.getCurrentId());
        return mainAiServiceImpl.chat(memoryId, userMessage, invocationParameters);
    }

    @Operation(summary = "联网搜索对话")
    @GetMapping("/chat/webSearch")
    public Flux<String> chatWithWebSearch(@RequestParam String memoryId, @RequestParam String userMessage){
        InvocationParameters invocationParameters = new InvocationParameters();
        invocationParameters.put("userId", BaseContext.getCurrentId());
        StringBuilder aiMessage = new StringBuilder();

        AtomicLong tokenUsage = new AtomicLong(-1);

        Flux<String> flux = webSearchAiService.chat(memoryId, userMessage, invocationParameters);
        return flux
                .doOnNext(aiMessage::append)
                .doOnComplete(() -> aiMessagePointcut.aiStreamDone(memoryId, aiMessage.toString(), tokenUsage.get()))
                .doOnError((e) -> log.error("流式传输异常", e));
    }

}
