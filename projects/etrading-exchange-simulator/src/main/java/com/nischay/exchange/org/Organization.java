package com.nischay.exchange.org;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable institutional organisation entity (IN-101).
 */
public record Organization(
        String orgId,
        String name,
        OrganizationType orgType,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {

    public Organization {
        if (orgId == null || !orgId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("orgId must match ^[A-Z0-9-]+$");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        Objects.requireNonNull(orgType, "orgType must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
