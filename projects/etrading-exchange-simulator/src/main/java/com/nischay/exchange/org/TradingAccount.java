package com.nischay.exchange.org;

import java.time.Instant;
import java.util.Objects;

/**
 * Distinct institutional trading account owned by an organisation (IN-101).
 * Never conflated with users, desks, or legal organisations.
 */
public record TradingAccount(
        String accountId,
        String orgId,
        String accountCode,
        String name,
        TradingAccountType accountType,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {

    public enum TradingAccountType {
        CLIENT_FUND,
        PROP,
        BROKER_FACILITATION,
        HOUSE
    }

    public TradingAccount {
        if (accountId == null || !accountId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("accountId must match ^[A-Z0-9-]+$");
        }
        if (orgId == null || !orgId.matches("^[A-Z0-9-]+$")) {
            throw new IllegalArgumentException("orgId must match ^[A-Z0-9-]+$");
        }
        if (accountCode == null || accountCode.isBlank()) {
            throw new IllegalArgumentException("accountCode must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        Objects.requireNonNull(accountType, "accountType must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
