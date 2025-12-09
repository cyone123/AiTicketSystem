package com.smartticket.ai.service.impl;

import com.smartticket.ai.service.MainAiService;
import com.smartticket.ai.utils.StreamingReactor;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import dev.langchain4j.data.message.*;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.rag.AugmentationRequest;
import dev.langchain4j.rag.AugmentationResult;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.query.Metadata;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;


@Slf4j
@Builder
public class MainAiServiceImpl implements MainAiService {

    private ChatMemoryProvider chatMemoryProvider;

    private RetrievalAugmentor retrievalAugmentor;

    private AiMessagePointcut aiMessagePointcut;

    private StreamingChatModel model;

    public Flux<String> chat(String memoryId, String userMessage) {
        //从chatMemory获取上下文消息
        List<ChatMessage> messages = getAndAddChatMessages(memoryId, userMessage);
        UserMessage inputMessage = UserMessage.from(TextContent.from(userMessage));
        //获取检索增强的消息
        ChatMessage augmentMessage = getRetrieverAugmentMessage(memoryId, inputMessage, messages);

        messages.add(augmentMessage);

        AtomicLong tokenUsage = new AtomicLong(-1);

        /* 3. 拼完整文本（给落库用）*/
        StringBuilder aiMessage = new StringBuilder();

        Flux<String> flux = StreamingReactor.flex(model, messages);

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
                })
                .doOnError((e) -> log.error("流式传输异常", e));
    }

    public List<ChatMessage> getAndAddChatMessages(String memoryId, String userMessage){
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        List<ChatMessage> chatMessages = chatMemory.messages();

        ChatMessage inputMessage = UserMessage.from(TextContent.from(userMessage));
        chatMemory.add(inputMessage);
        return chatMessages;
    }

    public ChatMessage getRetrieverAugmentMessage(String memoryId, UserMessage inputMessage, List<ChatMessage> messages){
        AugmentationRequest augmentationRequest = new AugmentationRequest(inputMessage, Metadata.from(inputMessage, memoryId, messages));
        AugmentationResult augmentationResult = retrievalAugmentor.augment(augmentationRequest);
        return augmentationResult.chatMessage();
    }
}

