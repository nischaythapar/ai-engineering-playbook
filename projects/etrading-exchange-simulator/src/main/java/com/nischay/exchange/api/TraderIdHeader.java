package com.nischay.exchange.api;

import java.util.regex.Pattern;

/**
 * Validates the simulated {@code X-Trader-Id} header at the API boundary before
 * touching writer queues or the database ({@code API_SPEC.md §1}).
 *
 * <p><strong>Note:</strong> This is a simulated local identity header, NOT real authentication.
 */
public final class TraderIdHeader {

    public static final String HEADER_NAME = "X-Trader-Id";
    private static final Pattern VALID_TRADER_ID = Pattern.compile("\\A[a-zA-Z0-9_-]{3,64}\\z");

    private TraderIdHeader() {
    }

    public static String requireValid(String headerValue) {
        if (headerValue == null || !VALID_TRADER_ID.matcher(headerValue).matches()) {
            throw new ApiValidationException(
                    "Header 'X-Trader-Id' is required and must match [a-zA-Z0-9_-]{3,64}");
        }
        return headerValue;
    }
}
