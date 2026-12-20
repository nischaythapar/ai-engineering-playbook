package com.nischay.exchange.api;

import java.util.List;

/**
 * Thrown for API-boundary validation failures (e.g., invalid {@code X-Trader-Id},
 * out-of-range query parameters, malformed UUID/cursor/status).
 * Mapped to {@code 400 VALIDATION_FAILED} by {@link GlobalExceptionHandler}.
 */
public final class ApiValidationException extends RuntimeException {

    private final List<String> errors;

    public ApiValidationException(String message) {
        this(message, List.of());
    }

    public ApiValidationException(String message, List<String> errors) {
        super(message);
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
