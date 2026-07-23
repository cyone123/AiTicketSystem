package com.smartticket.constant;

import java.util.Set;

public final class DocumentIngestJobStatus {

    private DocumentIngestJobStatus() {
    }

    public static final String PENDING = "PENDING";
    public static final String RUNNING = "RUNNING";
    public static final String RETRY_WAITING = "RETRY_WAITING";
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";

    public static final Set<String> ACTIVE = Set.of(PENDING, RUNNING, RETRY_WAITING);
}
