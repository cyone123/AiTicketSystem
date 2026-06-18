package com.smartticket.constant;

public final class SourceDocumentStatus {

    private SourceDocumentStatus() {
    }

    public static final int UPLOADED = 0;
    public static final int INGESTING = 1;
    public static final int READY = 2;
    public static final int FAILED = 3;
}