package com.smartticket.config;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockingRejectedExecutionHandlerTest {

    @Test
    void blocksProducerUntilQueueCapacityIsAvailable() throws Exception {
        ThreadPoolExecutor executor = executor();
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch thirdRan = new CountDownLatch(1);
        try {
            executor.execute(() -> {
                firstStarted.countDown();
                await(releaseFirst);
            });
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            executor.execute(() -> {
            });

            CompletableFuture<Void> producer = CompletableFuture.runAsync(
                    () -> executor.execute(thirdRan::countDown)
            );
            assertThrows(TimeoutException.class, () -> producer.get(150, TimeUnit.MILLISECONDS));

            releaseFirst.countDown();
            producer.get(2, TimeUnit.SECONDS);
            assertTrue(thirdRan.await(2, TimeUnit.SECONDS));
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsImmediatelyAfterShutdown() {
        ThreadPoolExecutor executor = executor();
        executor.shutdown();

        assertThrows(RejectedExecutionException.class, () -> executor.execute(() -> {
        }));
    }

    private ThreadPoolExecutor executor() {
        return new ThreadPoolExecutor(
                1,
                1,
                0,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1),
                new BlockingRejectedExecutionHandler()
        );
    }

    private void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
