package com.nischay.exchange.domain;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable execution (trade) identifier. Derived deterministically from
 * {@code (instrumentId, engineSeq, fillIndex)} for uniqueness across instruments,
 * sequences, fills, and restarts (ADR-0005, F-04).
 */
public record TradeId(UUID value) {

    private static final String NAMESPACE_PREFIX = "exchange-sim:trade:";

    public TradeId {
        Objects.requireNonNull(value, "tradeId must not be null");
    }

    public static TradeId of(UUID value) {
        return new TradeId(value);
    }

    public static TradeId deterministic(long instrumentId, long engineSeq, int fillIndex) {
        if (instrumentId <= 0) {
            throw new IllegalArgumentException("instrumentId must be > 0, got: " + instrumentId);
        }
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        if (fillIndex < 0) {
            throw new IllegalArgumentException("fillIndex must be >= 0, got: " + fillIndex);
        }
        String key = NAMESPACE_PREFIX + instrumentId + ":" + engineSeq + ":" + fillIndex;
        return new TradeId(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
