package com.smartticket.exception;

public class FileIsEmptyException extends RuntimeException {
    public FileIsEmptyException(String msg) {
        super(msg);
    }
}
