package com.smartticket.ai.service;

import com.smartticket.ai.utils.StreamingReactor;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import dev.langchain4j.data.message.*;
import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.rag.AugmentationRequest;
import dev.langchain4j.rag.AugmentationResult;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.query.Metadata;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Component
@Slf4j
public class MainAiServiceImpl {

    @Resource
    private OpenAiStreamingChatModel openAiStreamingChatModel;
    @Resource
    private ChatMemoryProvider chatMemoryProvider;
    @Resource
    private RetrievalAugmentor retrievalAugmentor;
    @Resource
    private AiMessagePointcut aiMessagePointcut;

    public Flux<String> chat(String memoryId, String userMessage, InvocationParameters invocationParameters) {
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        ChatMessage chatMessage = UserMessage.from(TextContent.from(userMessage));
        chatMemory.add(chatMessage);
        List<ChatMessage> messages = chatMemory.messages();

        AugmentationRequest augmentationRequest = new AugmentationRequest(chatMessage, Metadata.from(chatMessage, memoryId, messages));
        AugmentationResult augmentationResult = retrievalAugmentor.augment(augmentationRequest);
        ChatMessage message = augmentationResult.chatMessage();

        messages.add(message);

        AtomicLong tokenUsage = new AtomicLong(-1);

        /* 3. 拼完整文本（给落库用）*/
        StringBuilder aiMessage = new StringBuilder();

        Flux<String> flux = StreamingReactor.flex(openAiStreamingChatModel, messages);

        return flux.doOnNext(chunk -> {
                    if (chunk.startsWith("__TOKEN_USAGE__")) {
                        tokenUsage.set(Long.parseLong(chunk.substring(15)));
                    }else {
                        aiMessage.append(chunk);
                    }
                })
                .filter( chunk -> !chunk.startsWith("__TOKEN_USAGE__"))
                .doOnComplete(() -> {
                    aiMessagePointcut.aiStreamDone(memoryId, aiMessage.toString(), tokenUsage.get());
                    chatMemory.add(AiMessage.from(aiMessage.toString()));
                })
                .doOnError((e) -> log.error("流式传输异常", e));
    }
}

