package com.nischay.exchange.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * Opaque keyset cursor for {@code GET /v1/orders} ordered by
 * {@code (created_at DESC, order_id DESC)} — never uses SQL {@code OFFSET}.
 */
public record OrderCursor(Instant createdAt, UUID orderId) {

    public OrderCursor {
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(orderId, "orderId must not be null");
    }

    public String encode() {
        String raw = createdAt.getEpochSecond() + "." + createdAt.getNano() + ":" + orderId;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static OrderCursor decode(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("cursor must not be blank");
        }
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid order cursor encoding", e);
        }
        int sep = raw.indexOf(':');
        int dot = raw.indexOf('.');
        if (sep <= 0 || dot <= 0 || dot >= sep || sep == raw.length() - 1) {
            throw new IllegalArgumentException("Invalid order cursor format");
        }
        try {
            long epochSecond = Long.parseLong(raw.substring(0, dot));
            int nano = Integer.parseInt(raw.substring(dot + 1, sep));
            if (nano < 0 || nano > 999_999_999) {
                throw new IllegalArgumentException("Invalid order cursor nanos");
            }
            UUID orderId = UUID.fromString(raw.substring(sep + 1));
            return new OrderCursor(Instant.ofEpochSecond(epochSecond, nano), orderId);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid order cursor values", e);
        }
    }
}
