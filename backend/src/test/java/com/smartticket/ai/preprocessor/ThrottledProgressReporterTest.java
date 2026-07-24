package com.smartticket.ai.preprocessor;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThrottledProgressReporterTest {

    @Test
    void throttlesIntermediateEventsWithinTimeAndPercentageThresholds() {
        AtomicLong now = new AtomicLong();
        List<String> persisted = new ArrayList<>();
        ThrottledProgressReporter reporter = new ThrottledProgressReporter(
                (phase, current, total) -> persisted.add(phase + ":" + current),
                2000,
                5,
                now::get
        );

        reporter.report("EMBEDDING", 1, 100);
        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(500));
        reporter.report("EMBEDDING", 2, 100);
        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(500));
        reporter.report("EMBEDDING", 6, 100);

        assertEquals(List.of("EMBEDDING:1", "EMBEDDING:6"), persisted);
    }

    @Test
    void forwardsPhaseChangesAndCompletionImmediately() {
        AtomicLong now = new AtomicLong();
        List<String> persisted = new ArrayList<>();
        ThrottledProgressReporter reporter = new ThrottledProgressReporter(
                (phase, current, total) -> persisted.add(phase + ":" + current),
                10000,
                50,
                now::get
        );

        reporter.report("EMBEDDING", 1, 100);
        reporter.report("VECTOR_INDEXING", 2, 100);
        reporter.report("VECTOR_INDEXING", 100, 100);

        assertEquals(
                List.of("EMBEDDING:1", "VECTOR_INDEXING:2", "VECTOR_INDEXING:100"),
                persisted
        );
    }
}
