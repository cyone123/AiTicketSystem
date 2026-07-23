package com.smartticket.ai.preprocessor;

@FunctionalInterface
public interface IngestionProgressReporter {

    void report(String phase, int current, int total);

    static IngestionProgressReporter noop() {
        return (phase, current, total) -> {
        };
    }
}
