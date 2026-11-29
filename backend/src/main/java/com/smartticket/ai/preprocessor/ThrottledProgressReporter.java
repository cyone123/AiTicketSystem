package com.smartticket.ai.preprocessor;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Coalesces intermediate progress while preserving phase boundaries and completion events.
 */
public class ThrottledProgressReporter implements IngestionProgressReporter {

    private final IngestionProgressReporter delegate;
    private final long minIntervalNanos;
    private final int minPercent;
    private final LongSupplier nanoTime;

    private String lastPhase;
    private int lastPercent = -1;
    private long lastReportNanos;
    private boolean reported;

    public ThrottledProgressReporter(IngestionProgressReporter delegate,
                                     long minIntervalMs,
                                     int minPercent) {
        this(delegate, minIntervalMs, minPercent, System::nanoTime);
    }

    ThrottledProgressReporter(IngestionProgressReporter delegate,
                              long minIntervalMs,
                              int minPercent,
                              LongSupplier nanoTime) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.minIntervalNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0, minIntervalMs));
        this.minPercent = Math.max(0, Math.min(100, minPercent));
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    @Override
    public void assertOwned() {
        delegate.assertOwned();
    }

    @Override
    public synchronized void report(String phase, int current, int total) {
        assertOwned();
        long now = nanoTime.getAsLong();
        int percent = percentage(current, total);
        boolean phaseChanged = !Objects.equals(lastPhase, phase);
        boolean complete = total > 0 && current >= total;
        boolean intervalElapsed = !reported || now - lastReportNanos >= minIntervalNanos;
        boolean percentAdvanced = percent >= 0
                && (lastPercent < 0 || percent - lastPercent >= minPercent);

        if (!phaseChanged && !complete && !intervalElapsed && !percentAdvanced) {
            return;
        }

        delegate.report(phase, current, total);
        reported = true;
        lastPhase = phase;
        lastPercent = percent;
        lastReportNanos = now;
    }

    private int percentage(int current, int total) {
        if (total <= 0) {
            return -1;
        }
        long boundedCurrent = Math.max(0L, Math.min((long) current, (long) total));
        return (int) (boundedCurrent * 100L / total);
    }
}
