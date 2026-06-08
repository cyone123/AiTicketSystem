package com.smartticket.ai.service.impl;

import com.smartticket.ai.resilience.ResilientChatExecutor;
import com.smartticket.ai.service.MainAiService;
import com.smartticket.ai.utils.StreamAlreadyStartedException;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import com.smartticket.factory.AiModelFactory;
import dev.langchain4j.data.message.*;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.StreamingChatModel;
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

import static com.smartticket.factory.AiModelFactory.DEFAULT_MODEL_ID;


@Slf4j
@Component
public class MainAiServiceImpl implements MainAiService {

    @Resource
    private ChatMemoryProvider chatMemoryProvider;
    @Resource
    private AiMessagePointcut aiMessagePointcut;
    @Resource
    private AiModelFactory aiModelFactory;
    @Resource
    private ResilientChatExecutor resilientChatExecutor;

    /**
     * 无状态对话方法：模型由 modelId 解析，弹性能力（重试 + 熔断 + 降级）在流式调用处叠加。
     */
    @Override
    public Flux<String> chat(String memoryId, String userMessage, String systemPrompt,
                             String modelId, RetrievalAugmentor retrievalAugmentor) {
        StreamingChatModel model = aiModelFactory.getModel(modelId);

        //从chatMemory获取上下文消息
        List<ChatMessage> messages = getAndAddChatMessages(memoryId, userMessage, systemPrompt);

        UserMessage inputMessage = UserMessage.from(TextContent.from(userMessage));
        //获取检索增强的消息
        ChatMessage augmentMessage = getRetrieverAugmentMessage(memoryId, inputMessage, messages, retrievalAugmentor);

        messages.add(augmentMessage);

        AtomicLong tokenUsage = new AtomicLong(-1);

        /* 拼完整文本（给落库用）*/
        StringBuilder aiMessage = new StringBuilder();

        Flux<String> flux = streamWithFallback(modelId, model, messages);

        return flux.doOnNext(chunk -> {
                    if (chunk.startsWith("__TOKEN_USAGE__")) {
                        tokenUsage.set(Long.parseLong(chunk.substring(15)));
                    } else {
                        aiMessage.append(chunk);
                    }
                })
                .filter(chunk -> !chunk.startsWith("__TOKEN_USAGE__"))
                .doOnComplete(() -> aiMessagePointcut.aiStreamDone(memoryId, aiMessage.toString(), tokenUsage.get()))
                .doOnError(e -> log.error("流式传输最终失败: memoryId={}", memoryId, e));
    }

    /**
     * 弹性流式调用 + 自动降级。
     * <p>
     * 主模型经「重试 + 熔断」后仍失败（含熔断打开的快速失败）时，自动降级到默认模型重试一次。
     * 两种情况不降级：1) 请求的本就是默认模型；2) 流已开始输出（降级会导致内容重复）。
     */
    private Flux<String> streamWithFallback(String modelId, StreamingChatModel primary, List<ChatMessage> messages) {
        Flux<String> primaryFlux = resilientChatExecutor.execute(modelId, primary, messages);
        if (DEFAULT_MODEL_ID.equals(modelId)) {
            return primaryFlux;
        }
        return primaryFlux.onErrorResume(e -> {
            if (e instanceof StreamAlreadyStartedException) {
                return Flux.error(e);
            }
            log.warn("模型[{}]调用失败，自动降级到默认模型，原因={}", modelId, e.toString());
            StreamingChatModel fallback = aiModelFactory.getModel(DEFAULT_MODEL_ID);
            return resilientChatExecutor.execute(DEFAULT_MODEL_ID, fallback, messages);
        });
    }

    @Override
    public List<ChatMessage> getAndAddChatMessages(String memoryId, String userMessage, String systemPrompt) {
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        List<ChatMessage> chatMessages = chatMemory.messages();
        if (chatMessages.isEmpty()) {
            chatMemory.add(SystemMessage.from(systemPrompt));
            chatMessages.add(SystemMessage.from(systemPrompt));
        }

        ChatMessage inputMessage = UserMessage.from(TextContent.from(userMessage));
        chatMemory.add(inputMessage);
        return chatMessages;
    }

    @Override
    public ChatMessage getRetrieverAugmentMessage(String memoryId, UserMessage inputMessage,
                                                  List<ChatMessage> messages, RetrievalAugmentor retrievalAugmentor) {
        AugmentationRequest augmentationRequest = new AugmentationRequest(inputMessage, Metadata.from(inputMessage, memoryId, messages));
        AugmentationResult augmentationResult = retrievalAugmentor.augment(augmentationRequest);
        return augmentationResult.chatMessage();
    }
}
