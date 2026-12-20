package com.nischay.exchange.domain;

/**
 * Reasons an accepted order transitions to {@link OrderStatus#CANCELED} (F-07).
 */
public enum CancelReason {
    USER_REQUESTED,
    NO_LIQUIDITY,
    UNFILLED_REMAINDER
}
