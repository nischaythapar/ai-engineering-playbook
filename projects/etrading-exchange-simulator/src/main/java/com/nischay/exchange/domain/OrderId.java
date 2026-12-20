package com.nischay.exchange.domain;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable order identifier. Derived deterministically from {@code (traderId, clientOrderId)}
 * so replays produce bit-identical order IDs across restarts (ADR-0005, F-04).
 */
public record OrderId(UUID value) {

    private static final String NAMESPACE_PREFIX = "exchange-sim:order:";

    public OrderId {
        Objects.requireNonNull(value, "orderId must not be null");
    }

    public static OrderId of(UUID value) {
        return new OrderId(value);
    }

    public static OrderId deterministic(String traderId, String clientOrderId) {
        Objects.requireNonNull(traderId, "traderId must not be null");
        Objects.requireNonNull(clientOrderId, "clientOrderId must not be null");
        validateIdentifier(traderId, "traderId");
        validateIdentifier(clientOrderId, "clientOrderId");
        // Length-prefix traderId to prevent delimiter ambiguity (e.g., "a:b"+"c" vs "a"+"b:c").
        String key = NAMESPACE_PREFIX + traderId.length() + ":" + traderId + ":" + clientOrderId;
        return new OrderId(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
    }

    static void validateIdentifier(String value, String field) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (!value.equals(value.strip())) {
            throw new IllegalArgumentException(field + " must not have leading or trailing whitespace");
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                throw new IllegalArgumentException(field + " must not contain control characters");
            }
        }
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
