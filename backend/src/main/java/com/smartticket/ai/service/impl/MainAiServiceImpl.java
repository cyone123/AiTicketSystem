package com.smartticket.ai.service.impl;

import com.smartticket.ai.metrics.ChatMetrics;
import com.smartticket.ai.resilience.ResilientChatExecutor;
import com.smartticket.ai.resilience.ModelResilienceMetrics;
import com.smartticket.ai.service.MainAiService;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.ai.utils.StreamAlreadyStartedException;
import com.smartticket.aspect.pointcut.AiMessagePointcut;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.service.impl.RagTracePersistenceService;
import com.smartticket.vo.RagEvalStructuredResponseVO;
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

import java.util.ArrayList;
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
    @Resource
    private ModelResilienceMetrics modelResilienceMetrics;
    @Resource
    private RagTracePersistenceService ragTracePersistenceService;

    /**
     * 无状态对话方法：模型由 modelId 解析，弹性能力（重试 + 熔断 + 降级）在流式调用处叠加。
     */
    @Override
    public Flux<String> chat(String memoryId, String userMessage, String systemPrompt,
                             String modelId, RetrievalAugmentor retrievalAugmentor) {
        long startedAt = System.currentTimeMillis();
        RagTraceCollector traceCollector = RagTraceContext.start();
        initializeTrace(memoryId, userMessage, modelId, traceCollector, RagEvaluationConstants.TRACE_ONLINE);
        ChatMetrics metrics = ChatMetrics.forOnlineChat(traceCollector.getRequestId(),
                traceCollector.getUserId(), traceCollector.getSessionId(), modelId);

        List<ChatMessage> messages;
        ChatMessage augmentMessage;
        StreamingChatModel model;
        try {
            model = aiModelFactory.getModel(modelId);

            //从chatMemory获取上下文消息
            long memoryLoadStartedAt = System.nanoTime();
            try {
                messages = getAndAddChatMessages(memoryId, userMessage, systemPrompt);
            } finally {
                metrics.recordMemoryLoad(System.nanoTime() - memoryLoadStartedAt);
            }
            traceCollector.setMessageIndex(currentAiMessageIndex(messages));

            UserMessage inputMessage = UserMessage.from(TextContent.from(userMessage));
            //获取检索增强的消息
            long retrievalStartedAt = System.nanoTime();
            try {
                augmentMessage = getRetrieverAugmentMessage(memoryId, inputMessage, messages, retrievalAugmentor);
            } finally {
                metrics.recordRetrieval(System.nanoTime() - retrievalStartedAt);
                RagTraceContext.clear();
            }
        } catch (RuntimeException e) {
            // 流还没建立就失败（模型不存在 / 记忆或检索异常），同样输出一行指标日志便于定位
            metrics.fail(e);
            metrics.logSummary();
            throw e;
        }

        messages.add(augmentMessage);

        AtomicLong tokenUsage = new AtomicLong(-1);

        /* 拼完整文本（给落库用）*/
        StringBuilder aiMessage = new StringBuilder();

        Flux<String> flux = streamWithFallback(modelId, model, messages, traceCollector, metrics);

        return flux.doOnNext(chunk -> {
                    if (chunk.startsWith("__TOKEN_USAGE__")) {
                        tokenUsage.set(Long.parseLong(chunk.substring(15)));
                    } else {
                        aiMessage.append(chunk);
                    }
                })
                .filter(chunk -> !chunk.startsWith("__TOKEN_USAGE__"))
                .doOnComplete(() -> {
                    metrics.finish();
                    traceCollector.setAnswerPreview(aiMessage.toString());
                    traceCollector.setTokenUsage(tokenUsage.get());
                    traceCollector.setLatencyMs(System.currentTimeMillis() - startedAt);
                    ragTracePersistenceService.persistAsync(traceCollector);
                    // finish() 已在上面调用，此处快照里的 ttft/总耗时已就绪，随模型调用日志一并落库
                    aiMessagePointcut.aiStreamDone(memoryId, aiMessage.toString(), tokenUsage.get(),
                            metrics.snapshot());
                    metrics.logSummary();
                })
                .doOnError(e -> {
                    metrics.fail(e);
                    traceCollector.setErrorMessage(e.toString());
                    traceCollector.setLatencyMs(System.currentTimeMillis() - startedAt);
                    ragTracePersistenceService.persistAsync(traceCollector);
                    log.error("流式传输最终失败: memoryId={}", memoryId, e);
                    metrics.logSummary();
                })
                .doOnCancel(() -> {
                    // 前端提前关闭流：既不会走 complete 也不会走 error，单独补一行指标
                    metrics.cancel();
                    metrics.logSummary();
                });
    }

    /**
     * 弹性流式调用 + 自动降级。
     * <p>
     * 主模型经「重试 + 熔断」后仍失败（含熔断打开的快速失败）时，自动降级到默认模型重试一次。
     * 两种情况不降级：1) 请求的本就是默认模型；2) 流已开始输出（降级会导致内容重复）。
     */
    private Flux<String> streamWithFallback(String modelId, StreamingChatModel primary, List<ChatMessage> messages,
                                            RagTraceCollector traceCollector, ChatMetrics metrics) {
        Flux<String> primaryFlux = resilientChatExecutor.execute(modelId, primary, messages, metrics);
        if (DEFAULT_MODEL_ID.equals(modelId)) {
            return primaryFlux;
        }
        return primaryFlux.onErrorResume(e -> {
            if (e instanceof StreamAlreadyStartedException) {
                return Flux.error(e);
            }
            log.warn("模型[{}]调用失败，自动降级到默认模型，原因={}", modelId, e.toString());
            traceCollector.setFallbackModelId(DEFAULT_MODEL_ID);
            modelResilienceMetrics.recordFallback(modelId, DEFAULT_MODEL_ID);
            StreamingChatModel fallback = aiModelFactory.getModel(DEFAULT_MODEL_ID);
            return resilientChatExecutor.execute(DEFAULT_MODEL_ID, fallback, messages, metrics);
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

    public RagEvalStructuredResponseVO evaluateStructured(String question, String systemPrompt,
                                                          String modelId, RetrievalAugmentor retrievalAugmentor) {
        long startedAt = System.currentTimeMillis();
        String memoryId = "0:rag-eval-" + java.util.UUID.randomUUID();
        RagTraceCollector traceCollector = RagTraceContext.start();
        initializeTrace(memoryId, question, modelId, traceCollector, RagEvaluationConstants.TRACE_EVALUATION);
        traceCollector.setMessageIndex(0);
        ChatMetrics metrics = ChatMetrics.forEvaluation(traceCollector.getRequestId(),
                traceCollector.getUserId(), traceCollector.getSessionId(), modelId);

        AtomicLong tokenUsage = new AtomicLong(-1);
        StringBuilder answer = new StringBuilder();

        try {
            StreamingChatModel model = aiModelFactory.getModel(modelId);
            List<ChatMessage> messages = new ArrayList<>();
            messages.add(SystemMessage.from(systemPrompt));
            UserMessage inputMessage = UserMessage.from(TextContent.from(question));
            messages.add(inputMessage);
            long retrievalStartedAt = System.nanoTime();
            ChatMessage augmentMessage;
            try {
                augmentMessage = getRetrieverAugmentMessage(memoryId, inputMessage, messages, retrievalAugmentor);
            } finally {
                metrics.recordRetrieval(System.nanoTime() - retrievalStartedAt);
            }
            messages.add(augmentMessage);
            RagTraceContext.clear();

            streamWithFallback(modelId, model, messages, traceCollector, metrics)
                    .doOnNext(chunk -> {
                        if (chunk.startsWith("__TOKEN_USAGE__")) {
                            tokenUsage.set(Long.parseLong(chunk.substring(15)));
                        } else {
                            answer.append(chunk);
                        }
                    })
                    .blockLast();

            metrics.finish();
            traceCollector.setAnswerPreview(answer.toString());
            traceCollector.setTokenUsage(tokenUsage.get());
            traceCollector.setLatencyMs(System.currentTimeMillis() - startedAt);
            Long traceId = ragTracePersistenceService.persistNow(traceCollector).getId();
            return structuredResponse(answer.toString(), traceCollector, traceId, null);
        } catch (Exception e) {
            metrics.fail(e);
            RagTraceContext.clear();
            traceCollector.setErrorMessage(e.toString());
            traceCollector.setLatencyMs(System.currentTimeMillis() - startedAt);
            Long traceId = ragTracePersistenceService.persistNow(traceCollector).getId();
            return structuredResponse(answer.toString(), traceCollector, traceId, e.toString());
        } finally {
            metrics.logSummary();
        }
    }

    private void initializeTrace(String memoryId, String userMessage, String modelId,
                                 RagTraceCollector traceCollector, String traceType) {
        traceCollector.setTraceType(traceType);
        traceCollector.setQuestion(userMessage);
        traceCollector.setModelId(modelId);
        int separator = memoryId == null ? -1 : memoryId.indexOf(":");
        if (separator > 0) {
            try {
                traceCollector.setUserId(Long.valueOf(memoryId.substring(0, separator)));
            } catch (NumberFormatException ignored) {
                traceCollector.setUserId(null);
            }
            traceCollector.setSessionId(memoryId.substring(separator + 1));
        }
    }

    private int currentAiMessageIndex(List<ChatMessage> messages) {
        return (int) messages.stream().filter(msg -> msg instanceof UserMessage).count() - 1;
    }

    private RagEvalStructuredResponseVO structuredResponse(String answer, RagTraceCollector traceCollector,
                                                           Long traceId, String errorMessage) {
        String effectiveErrorMessage = errorMessage != null
                ? errorMessage
                : traceCollector.getErrorMessage();
        return RagEvalStructuredResponseVO.builder()
                .answer(answer)
                .traceId(traceId)
                .requestId(traceCollector.getRequestId())
                .routeDecision(traceCollector.getRouteDecision())
                .selectedKnowledgeBaseIds(traceCollector.selectedKnowledgeBaseIdsJson())
                .retrievedChunkIds(traceCollector.retrievedChunkIdsJson())
                .finalChunkIds(traceCollector.finalChunkIdsJson())
                .retrievedContexts(traceCollector.getRetrievedContexts())
                .finalContexts(traceCollector.getFinalContexts())
                .modelId(traceCollector.getModelId())
                .fallbackModelId(traceCollector.getFallbackModelId())
                .tokenUsage(traceCollector.getTokenUsage())
                .latencyMs(traceCollector.getLatencyMs())
                .errorMessage(effectiveErrorMessage)
                .build();
    }
}
