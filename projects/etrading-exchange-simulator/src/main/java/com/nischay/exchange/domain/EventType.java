package com.nischay.exchange.domain;

/**
 * Append-only order and trade lifecycle event types persisted in {@code order_events}.
 */
public enum EventType {
    ORDER_ACCEPTED,
    ORDER_REJECTED,
    ORDER_PARTIALLY_FILLED,
    ORDER_FILLED,
    ORDER_CANCELED,
    TRADE_EXECUTED
}
