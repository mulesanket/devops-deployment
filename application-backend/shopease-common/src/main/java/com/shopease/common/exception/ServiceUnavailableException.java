package com.shopease.common.exception;

/** A service we depend on is down, timed out, or returned an unexpected error. */
public class ServiceUnavailableException extends RuntimeException {
    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
