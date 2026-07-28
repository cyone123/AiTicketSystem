package com.smartticket.service;

import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

class AiMessagePersistenceServiceAsyncTest {

    private AnnotationConfigApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void invokesPersistenceOnDedicatedAsyncExecutor() throws Exception {
        context = new AnnotationConfigApplicationContext(TestConfiguration.class);
        AiMessagePersistenceService service = context.getBean(AiMessagePersistenceService.class);
        IModelCallLogService modelCallLogService = context.getBean(IModelCallLogService.class);
        CountDownLatch persisted = new CountDownLatch(1);
        AtomicReference<String> executionThread = new AtomicReference<>();
        doAnswer(invocation -> {
            executionThread.set(Thread.currentThread().getName());
            persisted.countDown();
            return true;
        }).when(modelCallLogService).save(any());

        service.saveModelCallLog(7L, "11", 20L, 30L, 40L, System.nanoTime());

        assertTrue(AopUtils.isAopProxy(service));
        assertTrue(persisted.await(2, TimeUnit.SECONDS));
        assertTrue(executionThread.get().startsWith("test-ai-persist-"));
    }

    @Configuration
    @EnableAsync
    @EnableAspectJAutoProxy
    static class TestConfiguration {

        @Bean
        AiMessagePersistenceService aiMessagePersistenceService() {
            return new AiMessagePersistenceService();
        }

        @Bean(name = "aiMessagePersistExecutor")
        Executor aiMessagePersistExecutor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(1);
            executor.setMaxPoolSize(1);
            executor.setQueueCapacity(5);
            executor.setThreadNamePrefix("test-ai-persist-");
            executor.initialize();
            return executor;
        }

        @Bean
        ChatMemoryStore chatMemoryStore() {
            return Mockito.mock(ChatMemoryStore.class);
        }

        @Bean
        IMessageFeedbackService messageFeedbackService() {
            return Mockito.mock(IMessageFeedbackService.class);
        }

        @Bean
        StringRedisTemplate stringRedisTemplate() {
            StringRedisTemplate template = Mockito.mock(StringRedisTemplate.class);
            Mockito.when(template.opsForValue()).thenReturn(Mockito.mock(
                    org.springframework.data.redis.core.ValueOperations.class));
            return template;
        }

        @Bean
        IModelCallLogService modelCallLogService() {
            return Mockito.mock(IModelCallLogService.class);
        }
    }
}
