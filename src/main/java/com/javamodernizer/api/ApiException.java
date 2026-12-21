package com.javamodernizer.api;

import com.javamodernizer.engine.ConversionError;
import org.springframework.http.HttpStatus;

/**
 * A client-facing API failure carrying the HTTP status and a structured error.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final ConversionError error;

    public ApiException(HttpStatus status, String message) {
        this(status, ConversionError.of(message));
    }

    public ApiException(HttpStatus status, ConversionError error) {
        super(error.message());
        this.status = status;
        this.error = error;
    }

    public HttpStatus status() {
        return status;
    }

    public ConversionError error() {
        return error;
    }
}
