package com.nischay.exchange.domain;

/**
 * Pre-book domain validation rejection reasons for orders targeting <strong>known</strong> instruments.
 * Unknown symbols return {@code 404 INSTRUMENT_NOT_FOUND} at the service/API boundary without
 * creating a persisted order row (F-01).
 */
public enum RejectReason {
    INSTRUMENT_HALTED,
    INVALID_PRICE,
    PRICE_NOT_ALIGNED,
    PRICE_OUT_OF_BAND,
    INVALID_QUANTITY,
    QUANTITY_NOT_ALIGNED,
    MARKET_ORDER_PRICE_FORBIDDEN,
    LIMIT_ORDER_PRICE_REQUIRED,
    TIME_IN_FORCE_NOT_SUPPORTED
}
