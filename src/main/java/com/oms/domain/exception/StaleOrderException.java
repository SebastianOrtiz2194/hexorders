package com.oms.domain.exception;

public class StaleOrderException extends RuntimeException {
    public StaleOrderException(String message) {
        super(message);
    }
}
