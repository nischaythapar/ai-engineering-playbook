package com.nischay.exchange.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable uppercase ASCII instrument ticker symbol (1–12 alphanumeric characters).
 */
public record Symbol(String value) {

    // Use \A and \z (not ^ and $) so trailing LF/CRLF cannot match in Java regex.
    private static final Pattern VALID_PATTERN = Pattern.compile("\\A[A-Z0-9]{1,12}\\z");

    public Symbol {
        Objects.requireNonNull(value, "symbol must not be null");
        if (!VALID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid symbol '" + value + "': must match strict uppercase ASCII ^[A-Z0-9]{1,12}$");
        }
    }

    public static Symbol of(String value) {
        return new Symbol(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
