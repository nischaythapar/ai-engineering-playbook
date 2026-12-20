package com.nischay.exchange.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only audit repository for {@code auth_audit_events}. Never stores passwords or session IDs. */
@Repository
public class AuthAuditRepository {

    private final JdbcClient jdbcClient;

    public AuthAuditRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void record(
            String eventType,
            UUID actorUserId,
            UUID targetUserId,
            String username,
            String correlationId,
            Instant occurredAt
    ) {
        String safeUsername = username == null ? null
                : (username.length() > 64 ? username.substring(0, 64) : username);
        String safeCorr = correlationId == null ? null
                : (correlationId.length() > 64 ? correlationId.substring(0, 64) : correlationId);
        jdbcClient.sql("""
                INSERT INTO auth_audit_events (
                    event_type, actor_user_id, target_user_id, username, correlation_id, occurred_at
                ) VALUES (
                    :eventType, :actorUserId, :targetUserId, :username, :correlationId, :occurredAt
                )
                """)
                .param("eventType", eventType)
                .param("actorUserId", actorUserId)
                .param("targetUserId", targetUserId)
                .param("username", safeUsername)
                .param("correlationId", safeCorr)
                .param("occurredAt", Timestamp.from(occurredAt))
                .update();
    }
}
