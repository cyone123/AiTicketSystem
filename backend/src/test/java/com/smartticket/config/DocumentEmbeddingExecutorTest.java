package com.smartticket.config;

import com.smartticket.properties.DocumentIngestionProperties;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class DocumentEmbeddingExecutorTest {

    @Test
    void createsFixedBoundedEmbeddingExecutor() {
        DocumentIngestionProperties properties = new DocumentIngestionProperties();
        properties.setEmbeddingConcurrency(3);
        properties.setEmbeddingQueueCapacity(5);
        Executor configured = new AsyncConfig().documentEmbeddingExecutor(properties);
        ThreadPoolTaskExecutor executor = assertInstanceOf(ThreadPoolTaskExecutor.class, configured);

        try {
            assertEquals(3, executor.getCorePoolSize());
            assertEquals(3, executor.getMaxPoolSize());
            assertEquals(5, executor.getThreadPoolExecutor().getQueue().remainingCapacity());
            assertInstanceOf(
                    BlockingRejectedExecutionHandler.class,
                    executor.getThreadPoolExecutor().getRejectedExecutionHandler()
            );
        } finally {
            executor.shutdown();
        }
    }
}
