package com.smartticket.constant;

public final class DocumentIngestJobPhase {

    private DocumentIngestJobPhase() {
    }

    public static final String SUBMITTED = "SUBMITTED";
    public static final String PARSING = "PARSING";
    public static final String PREPROCESSING = "PREPROCESSING";
    public static final String EMBEDDING = "EMBEDDING";
    public static final String VECTOR_INDEXING = "VECTOR_INDEXING";
    public static final String BM25_INDEXING = "BM25_INDEXING";
    public static final String PUBLISHING = "PUBLISHING";
    public static final String CLEANUP = "CLEANUP";
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";
}
