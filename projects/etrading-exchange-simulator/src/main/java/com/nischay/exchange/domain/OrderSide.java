package com.nischay.exchange.domain;

/**
 * Order book side: {@code BUY} (bid) or {@code SELL} (ask).
 */
public enum OrderSide {
    BUY,
    SELL;

    public OrderSide opposite() {
        return this == BUY ? SELL : BUY;
    }
}
