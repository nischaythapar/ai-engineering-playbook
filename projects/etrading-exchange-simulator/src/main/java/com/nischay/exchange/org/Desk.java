package com.nischay.exchange.org;

import java.time.Instant;
import java.util.Objects;

/**
 * Organisation-owned institutional desk (IN-101).
 */
public record Desk(
        String deskId,
        String orgId,
        String code,
        String name,
        DeskType deskType,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {

    public enum DeskType {
        EXECUTION,
        PM,
        SALES_TRADING,
        MARKET_OPS,
        RISK,
        COMPLIANCE,
        OPS
    }

    public Desk {
        if (deskId == null || !deskId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("deskId must match ^[A-Z0-9-]+$");
        }
        if (orgId == null || !orgId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("orgId must match ^[A-Z0-9-]+$");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        Objects.requireNonNull(deskType, "deskType must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
