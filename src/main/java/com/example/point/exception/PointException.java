package com.example.point.exception;

import org.springframework.http.HttpStatus;

public class PointException extends RuntimeException {

    private final HttpStatus status;

    public PointException(String message) {
        super(message);
        this.status = HttpStatus.BAD_REQUEST;
    }

    public PointException(String message, HttpStatus status) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
