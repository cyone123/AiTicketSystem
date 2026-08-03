package com.smartticket.aspect;

import com.smartticket.ai.metrics.ChatMetricsSnapshot;
import com.smartticket.service.AiMessagePersistenceService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import jakarta.annotation.Resource;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

@Component
@Aspect
public class AiMessageAspect {

    @Resource
    private ChatMemoryProvider chatMemoryProvider;
    @Resource
    private AiMessagePersistenceService aiMessagePersistenceService;

    @AfterReturning(value = "execution(* com.smartticket.aspect.pointcut.AiMessagePointcut.aiStreamDone(..)) && args(memoryId, aiMessage, tokenUsage, metrics)", argNames = "memoryId, aiMessage, tokenUsage, metrics")
    public void persistCompletedStream(String memoryId, String aiMessage, Long tokenUsage,
                                       ChatMetricsSnapshot metrics) {
        String sessionId = memoryId.substring(memoryId.indexOf(":") + 1);
        Long userId = Long.valueOf(memoryId.substring(0, memoryId.indexOf(":")));

        // 会话记忆同步更新，保证紧接着到来的下一轮请求一定能看到本轮 AI 回答。
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        chatMemory.add(AiMessage.from(aiMessage));

        // 必须跨 Bean 调用，才能经过 Spring @Async 代理。
        long dispatchedAtNanos = System.nanoTime();
        aiMessagePersistenceService.saveModelCallLog(
                userId, sessionId, tokenUsage, metrics.ttftMs(), metrics.totalMs(),
                dispatchedAtNanos, metrics.experimentId(), metrics.requestId());
        aiMessagePersistenceService.saveMessageFeedback(
                userId, sessionId, dispatchedAtNanos, metrics.experimentId(), metrics.requestId());
    }
}
