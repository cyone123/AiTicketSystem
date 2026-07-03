package com.smartticket.ai.trace;

public final class RagTraceContext {

    private static final ThreadLocal<RagTraceCollector> CURRENT = new ThreadLocal<>();

    private RagTraceContext() {
    }

    public static RagTraceCollector start() {
        RagTraceCollector collector = new RagTraceCollector();
        CURRENT.set(collector);
        return collector;
    }

    public static RagTraceCollector current() {
        return CURRENT.get();
    }

    public static void set(RagTraceCollector collector) {
        CURRENT.set(collector);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
