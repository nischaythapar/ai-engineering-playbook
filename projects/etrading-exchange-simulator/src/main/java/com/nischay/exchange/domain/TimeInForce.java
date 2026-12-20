package com.nischay.exchange.domain;

/**
 * Explicit time-in-force policy (F-07):
 * {@code GTC} for resting {@code LIMIT} orders, {@code IOC} for {@code MARKET} orders.
 */
public enum TimeInForce {
    GTC,
    IOC
}
