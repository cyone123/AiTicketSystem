package com.smartticket.service;

import com.smartticket.entity.MessageFeedback;
import com.smartticket.entity.ModelCallLog;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 对话完成后的附属持久化。
 *
 * <p>该类必须与调用它的 Aspect 分离，确保调用经过 Spring 代理并真正提交到
 * {@code aiMessagePersistExecutor}。会话记忆本身仍由 Aspect 同步写入，以保证下一轮上下文一致性。</p>
 */
@Service
@Slf4j
public class AiMessagePersistenceService {

    @Resource
    private ChatMemoryStore chatMemoryStore;
    @Resource
    private IMessageFeedbackService messageFeedbackService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IModelCallLogService modelCallLogService;

    @Async("aiMessagePersistExecutor")
    public void saveMessageFeedback(Long userId, String sessionId, long dispatchedAtNanos) {
        saveMessageFeedback(userId, sessionId, dispatchedAtNanos, null, null);
    }

    @Async("aiMessagePersistExecutor")
    public void saveMessageFeedback(Long userId, String sessionId, long dispatchedAtNanos,
                                    String experimentId, String requestId) {
        long startedAtNanos = System.nanoTime();
        boolean success = false;
        try {
            List<ChatMessage> messages = chatMemoryStore.getMessages(userId + ":" + sessionId);
            int currentAiMessageCount = (int) messages.stream()
                    .filter(message -> message instanceof UserMessage)
                    .count() - 1;
            messageFeedbackService.save(
                    new MessageFeedback(null, sessionId, userId, currentAiMessageCount, null));
            success = true;
        } finally {
            logPersistenceMetrics("message_feedback", dispatchedAtNanos, startedAtNanos, success,
                    experimentId, requestId);
        }
    }

    @Async("aiMessagePersistExecutor")
    public void saveModelCallLog(Long userId, String sessionId, Long tokenUsage,
                                 Long ttftMs, Long totalDurationMs, long dispatchedAtNanos) {
        saveModelCallLog(userId, sessionId, tokenUsage, ttftMs, totalDurationMs,
                dispatchedAtNanos, null, null);
    }

    @Async("aiMessagePersistExecutor")
    public void saveModelCallLog(Long userId, String sessionId, Long tokenUsage,
                                 Long ttftMs, Long totalDurationMs, long dispatchedAtNanos,
                                 String experimentId, String requestId) {
        long startedAtNanos = System.nanoTime();
        boolean success = false;
        try {
            stringRedisTemplate.opsForValue().increment("tokenUsage:totalTokenCount", tokenUsage);
            ModelCallLog modelCallLog = ModelCallLog.builder()
                    .userId(userId)
                    .sessionId(Long.valueOf(sessionId))
                    .totalTokenUsage(tokenUsage)
                    .ttftMs(ttftMs)
                    .totalDurationMs(totalDurationMs)
                    .lastConversationTime(LocalDateTime.now())
                    .build();
            modelCallLogService.save(modelCallLog);
            success = true;
        } finally {
            logPersistenceMetrics("model_call_log", dispatchedAtNanos, startedAtNanos, success,
                    experimentId, requestId);
        }
    }

    private void logPersistenceMetrics(String operation,
                                       long dispatchedAtNanos,
                                       long startedAtNanos,
                                       boolean success,
                                       String experimentId,
                                       String requestId) {
        long finishedAtNanos = System.nanoTime();
        log.info("AI消息附属持久化指标: experimentId={}, requestId={}, operation={}, queueWaitMs={}, durationMs={}, success={}",
                experimentId,
                requestId,
                operation,
                toMillis(startedAtNanos - dispatchedAtNanos),
                toMillis(finishedAtNanos - startedAtNanos),
                success);
    }

    private long toMillis(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, nanos));
    }
}
