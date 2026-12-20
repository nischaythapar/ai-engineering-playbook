package com.nischay.exchange.persistence;

import com.nischay.exchange.domain.EventType;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.engine.EngineEvent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Append-only Spring JDBC repository for {@code order_events} (F-12 versioned JSONB payloads).
 */
@Repository
public class OrderEventRepository {

    private final JdbcClient jdbcClient;

    public OrderEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insertAll(List<EngineEvent> events) {
        Objects.requireNonNull(events, "events must not be null");
        for (EngineEvent event : events) {
            jdbcClient.sql("""
                    INSERT INTO order_events (
                        instrument_id, order_id, engine_seq, event_index,
                        event_type, payload_json, correlation_id, occurred_at
                    ) VALUES (
                        :instrumentId, :orderId, :engineSeq, :eventIndex,
                        :eventType, CAST(:payloadJson AS jsonb), :correlationId, :occurredAt
                    )
                    """)
                    .param("instrumentId", event.instrumentId())
                    .param("orderId", event.orderId().value())
                    .param("engineSeq", event.engineSeq())
                    .param("eventIndex", event.eventIndex())
                    .param("eventType", event.eventType().name())
                    .param("payloadJson", event.payloadJson())
                    .param("correlationId", event.correlationId())
                    .param("occurredAt", Timestamp.from(event.occurredAt()))
                    .update();
        }
    }

    public List<EngineEvent> findByOrderId(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return jdbcClient.sql("""
                SELECT instrument_id, engine_seq, event_index, order_id,
                       event_type, payload_json::text AS payload_json, correlation_id, occurred_at
                FROM order_events
                WHERE order_id = :orderId
                ORDER BY engine_seq ASC, event_index ASC
                """)
                .param("orderId", orderId.value())
                .query(OrderEventRepository::mapRow)
                .list();
    }

    public List<EngineEvent> findAllByInstrument(long instrumentId) {
        return jdbcClient.sql("""
                SELECT instrument_id, engine_seq, event_index, order_id,
                       event_type, payload_json::text AS payload_json, correlation_id, occurred_at
                FROM order_events
                WHERE instrument_id = :instrumentId
                ORDER BY engine_seq ASC, event_index ASC
                """)
                .param("instrumentId", instrumentId)
                .query(OrderEventRepository::mapRow)
                .list();
    }

    private static EngineEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new EngineEvent(
                rs.getLong("instrument_id"),
                rs.getLong("engine_seq"),
                rs.getInt("event_index"),
                OrderId.of(rs.getObject("order_id", UUID.class)),
                EventType.valueOf(rs.getString("event_type")),
                rs.getString("payload_json"),
                rs.getString("correlation_id"),
                rs.getTimestamp("occurred_at").toInstant()
        );
    }
}
