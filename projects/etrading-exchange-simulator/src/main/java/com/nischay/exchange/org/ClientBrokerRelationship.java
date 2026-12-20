package com.nischay.exchange.org;

import java.time.Instant;
import java.util.Objects;

/**
 * Buy-side client to sell-side broker relationship (IN-101).
 * Existence of a relationship alone does NOT grant unrestricted client-data access.
 */
public record ClientBrokerRelationship(
        String relationshipId,
        String clientOrgId,
        String brokerOrgId,
        RelationshipStatus status,
        boolean dmaEnabled,
        Instant createdAt,
        Instant updatedAt
) {

    public enum RelationshipStatus {
        ACTIVE,
        SUSPENDED,
        TERMINATED
    }

    public ClientBrokerRelationship {
        if (relationshipId == null || !relationshipId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("relationshipId must match ^[A-Z0-9-]+$");
        }
        if (clientOrgId == null || !clientOrgId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("clientOrgId must match ^[A-Z0-9-]+$");
        }
        if (brokerOrgId == null || !brokerOrgId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("brokerOrgId must match ^[A-Z0-9-]+$");
        }
        if (clientOrgId.equals(brokerOrgId)) {
            throw new IllegalArgumentException("clientOrgId and brokerOrgId must differ");
        }
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
