package com.smartticket.aspect;

import com.smartticket.entity.MessageFeedback;
import com.smartticket.entity.ModelCallLog;
import com.smartticket.service.impl.MessageFeedbackServiceImpl;
import com.smartticket.service.impl.ModelCallLogServiceImpl;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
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
    private MessageFeedbackServiceImpl messageFeedbackService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private ModelCallLogServiceImpl modelCallLogService;

    @AfterReturning(value = "execution(* com.smartticket.aspect.pointcut.AiMessagePointcut.aiStreamDone(..)) && args(memoryId, aiMessage, tokenUsage)", argNames = "memoryId, aiMessage, tokenUsage")
    public void before(String memoryId, String aiMessage, Long tokenUsage){
        String sessionId = memoryId.substring(memoryId.indexOf(":") + 1);
        Long userId = Long.valueOf(memoryId.substring(0, memoryId.indexOf(":")));

        saveToModelCallLog(userId, sessionId, tokenUsage);

        saveToMessageFeedback(userId, sessionId, aiMessage);

    }

    @Async("aiMessagePersistExecutor")
    public void saveToMessageFeedback(Long userId,String sessionId, String aiMessage){
        List<ChatMessage> messages = chatMemoryStore.getMessages(userId + ":" + sessionId);
        int currentAiMessageCount = (int) messages.stream().filter(msg -> msg instanceof UserMessage).count() - 1;
        messageFeedbackService.save(new MessageFeedback(null, sessionId, userId, currentAiMessageCount, null));
    }

    @Async("aiMessagePersistExecutor")
    public void saveToModelCallLog(Long userId, String sessionId, Long tokenUsage){
        stringRedisTemplate.opsForValue().increment("tokenUsage:totalTokenCount", tokenUsage);
        ModelCallLog modelCallLog = ModelCallLog.builder()
                .userId(userId)
                .sessionId(Long.valueOf(sessionId))
                .totalTokenUsage(tokenUsage)
                .lastConversationTime(LocalDateTime.now())
                .build();
        modelCallLogService.save(modelCallLog);
    }



}
