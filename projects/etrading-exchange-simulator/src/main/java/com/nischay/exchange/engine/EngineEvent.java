package com.nischay.exchange.engine;

import com.nischay.exchange.domain.EventType;
import com.nischay.exchange.domain.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable append-only lifecycle or trade event emitted by {@link MatchingEngine}.
 * Every {@code payloadJson} carries {@code "schemaVersion":1} for replay evolution (F-12).
 */
public record EngineEvent(
        long instrumentId,
        long engineSeq,
        int eventIndex,
        OrderId orderId,
        EventType eventType,
        String payloadJson,
        String correlationId,
        Instant occurredAt
) {

    public static final int SCHEMA_VERSION = 1;
    // Allow optional JSONB whitespace after colon when PostgreSQL serializes payload_json::text.
    private static final Pattern SCHEMA_VERSION_1 = Pattern.compile("\"schemaVersion\"\\s*:\\s*1\\b");

    public EngineEvent {
        if (instrumentId <= 0) {
            throw new IllegalArgumentException("instrumentId must be > 0, got: " + instrumentId);
        }
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        if (eventIndex < 0) {
            throw new IllegalArgumentException("eventIndex must be >= 0, got: " + eventIndex);
        }
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(payloadJson, "payloadJson must not be null");
        if (!SCHEMA_VERSION_1.matcher(payloadJson).find()) {
            throw new IllegalArgumentException("payloadJson must include \"schemaVersion\":1");
        }
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
}
