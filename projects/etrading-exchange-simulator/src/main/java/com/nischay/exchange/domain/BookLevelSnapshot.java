package com.nischay.exchange.domain;

import java.util.Objects;

/**
 * Immutable aggregated price level entry inside an {@link OrderBookSnapshot}.
 */
public record BookLevelSnapshot(
        PriceTicks priceTicks,
        Quantity totalQty,
        int orderCount
) {

    public BookLevelSnapshot {
        Objects.requireNonNull(priceTicks, "priceTicks must not be null");
        Objects.requireNonNull(totalQty, "totalQty must not be null");
        if (orderCount <= 0) {
            throw new IllegalArgumentException("orderCount must be > 0, got: " + orderCount);
        }
        if (totalQty.value() < orderCount) {
            throw new IllegalArgumentException(
                    "totalQty (" + totalQty.value() + ") must be >= orderCount (" + orderCount + ")");
        }
    }
}
