package com.company.request_log_service.core;

// Ошибка формата: повторять бессмысленно, сразу в DLQ
public class NonRetryableException extends RuntimeException {
    public NonRetryableException(String message) {
        super(message);
    }
}