package com.nischay.exchange.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * Opaque base64url keyset cursor encoding {@code (engineSeq, fillIndex)} for trade tape pagination.
 */
public record TradeCursor(long engineSeq, int fillIndex) {

    public TradeCursor {
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        if (fillIndex < 0) {
            throw new IllegalArgumentException("fillIndex must be >= 0, got: " + fillIndex);
        }
    }

    public String encode() {
        String raw = engineSeq + ":" + fillIndex;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static TradeCursor decode(String token) {
        Objects.requireNonNull(token, "cursor must not be null");
        if (token.isBlank()) {
            throw new IllegalArgumentException("cursor must not be blank");
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = decoded.split(":", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid trade cursor format");
            }
            return new TradeCursor(Long.parseLong(parts[0]), Integer.parseInt(parts[1]));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid trade cursor token", e);
        }
    }
}
