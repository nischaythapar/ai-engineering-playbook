package com.nischay.exchange.domain;

/**
 * Five mutually exclusive order lifecycle states using standardized US spelling (F-02).
 *
 * <p>{@code NEW} means accepted and resting on the book with zero fills.
 * Active/open orders are strictly {@code NEW} or {@code PARTIALLY_FILLED}.
 * There is no redundant {@code OPEN} state.
 */
public enum OrderStatus {
    NEW,
    PARTIALLY_FILLED,
    FILLED,
    CANCELED,
    REJECTED;

    public boolean isActive() {
        return this == NEW || this == PARTIALLY_FILLED;
    }

    public boolean isTerminal() {
        return !isActive();
    }
}
