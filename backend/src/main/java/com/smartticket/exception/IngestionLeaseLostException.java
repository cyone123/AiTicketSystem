package com.smartticket.exception;

public class IngestionLeaseLostException extends RuntimeException {
    public IngestionLeaseLostException(Long jobId) {
        super("Document ingestion lease was lost for job " + jobId);
    }
}
