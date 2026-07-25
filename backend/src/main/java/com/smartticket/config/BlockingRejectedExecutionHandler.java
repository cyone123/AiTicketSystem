package com.smartticket.config;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Applies interruptible producer backpressure without exceeding pool concurrency.
 */
public class BlockingRejectedExecutionHandler implements RejectedExecutionHandler {

    private static final long SHUTDOWN_CHECK_INTERVAL_MS = 100;

    @Override
    public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
        try {
            while (!executor.isShutdown()) {
                if (executor.getQueue().offer(task, SHUTDOWN_CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
                    if (!executor.isShutdown() || !executor.remove(task)) {
                        return;
                    }
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RejectedExecutionException("Interrupted while waiting for embedding queue capacity", e);
        }
        throw new RejectedExecutionException("Embedding executor is shutting down");
    }
}
