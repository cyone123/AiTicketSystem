package com.smartticket.aspect;

import com.smartticket.ai.metrics.ChatMetricsSnapshot;
import com.smartticket.entity.MessageFeedback;
import com.smartticket.entity.ModelCallLog;
import com.smartticket.service.impl.MessageFeedbackServiceImpl;
import com.smartticket.service.impl.ModelCallLogServiceImpl;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import jakarta.annotation.Resource;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Aspect
public class AiMessageAspect {

    @Resource
    private ChatMemoryStore chatMemoryStore;
    @Resource
    private ChatMemoryProvider chatMemoryProvider;
    @Resource
    private MessageFeedbackServiceImpl messageFeedbackService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private ModelCallLogServiceImpl modelCallLogService;

    @AfterReturning(value = "execution(* com.smartticket.aspect.pointcut.AiMessagePointcut.aiStreamDone(..)) && args(memoryId, aiMessage, tokenUsage, metrics)", argNames = "memoryId, aiMessage, tokenUsage, metrics")
    public void before(String memoryId, String aiMessage, Long tokenUsage, ChatMetricsSnapshot metrics){
        String sessionId = memoryId.substring(memoryId.indexOf(":") + 1);
        Long userId = Long.valueOf(memoryId.substring(0, memoryId.indexOf(":")));
        //将ai消息加入chatMemory上下文
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        chatMemory.add(AiMessage.from(aiMessage));
        //将模型调用日志存到数据库
        saveToModelCallLog(userId, sessionId, tokenUsage, metrics.ttftMs(), metrics.totalMs());
        //将消息反馈信息预存到数据库
        saveToMessageFeedback(userId, sessionId, aiMessage);
    }

    @Async("aiMessagePersistExecutor")
    public void saveToMessageFeedback(Long userId,String sessionId, String aiMessage){
        List<ChatMessage> messages = chatMemoryStore.getMessages(userId + ":" + sessionId);
        int currentAiMessageCount = (int) messages.stream().filter(msg -> msg instanceof UserMessage).count() - 1;
        messageFeedbackService.save(new MessageFeedback(null, sessionId, userId, currentAiMessageCount, null));
    }

    @Async("aiMessagePersistExecutor")
    public void saveToModelCallLog(Long userId, String sessionId, Long tokenUsage,
                                   Long ttftMs, Long totalDurationMs){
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
    }



}
