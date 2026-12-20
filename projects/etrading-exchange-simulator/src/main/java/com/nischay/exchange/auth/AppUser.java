package com.nischay.exchange.auth;

import java.time.Instant;
import java.util.UUID;

/** Internal database representation of {@code app_users}. Never expose directly in API responses. */
public record AppUser(
        UUID userId,
        String username,
        String passwordHash,
        UserRole role,
        String traderId,
        boolean enabled,
        int failedLoginAttempts,
        Instant lockedUntil,
        Instant createdAt,
        Instant updatedAt
) {
}
