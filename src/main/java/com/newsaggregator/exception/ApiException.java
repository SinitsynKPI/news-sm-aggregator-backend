package com.newsaggregator.exception;

import org.springframework.http.HttpStatus;

/** Очікувана бізнес-помилка з HTTP-статусом. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
    public HttpStatus status() { return status; }
}
