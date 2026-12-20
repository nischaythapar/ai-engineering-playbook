package com.nischay.exchange.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable trade execution produced when an aggressor (taker) order matches
 * against a resting (maker) order at the maker's price (ADR-0005, F-04).
 */
public record Execution(
        TradeId tradeId,
        long instrumentId,
        long engineSeq,
        int fillIndex,
        OrderId buyOrderId,
        OrderId sellOrderId,
        OrderId takerOrderId,
        OrderId makerOrderId,
        OrderSide aggressorSide,
        PriceTicks priceTicks,
        Quantity quantity,
        Instant executedAt
) {

    public Execution {
        Objects.requireNonNull(tradeId, "tradeId must not be null");
        if (instrumentId <= 0) {
            throw new IllegalArgumentException("instrumentId must be > 0, got: " + instrumentId);
        }
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        if (fillIndex < 0) {
            throw new IllegalArgumentException("fillIndex must be >= 0, got: " + fillIndex);
        }
        Objects.requireNonNull(buyOrderId, "buyOrderId must not be null");
        Objects.requireNonNull(sellOrderId, "sellOrderId must not be null");
        Objects.requireNonNull(takerOrderId, "takerOrderId must not be null");
        Objects.requireNonNull(makerOrderId, "makerOrderId must not be null");
        Objects.requireNonNull(aggressorSide, "aggressorSide must not be null");
        Objects.requireNonNull(priceTicks, "priceTicks must not be null");
        Objects.requireNonNull(quantity, "quantity must not be null");
        Objects.requireNonNull(executedAt, "executedAt must not be null");

        if (buyOrderId.equals(sellOrderId)) {
            throw new IllegalArgumentException("buyOrderId and sellOrderId must be distinct");
        }
        if (takerOrderId.equals(makerOrderId)) {
            throw new IllegalArgumentException("takerOrderId and makerOrderId must be distinct");
        }
        if (aggressorSide == OrderSide.BUY) {
            if (!takerOrderId.equals(buyOrderId) || !makerOrderId.equals(sellOrderId)) {
                throw new IllegalArgumentException(
                        "BUY aggressor requires taker==buyOrderId and maker==sellOrderId");
            }
        } else {
            if (!takerOrderId.equals(sellOrderId) || !makerOrderId.equals(buyOrderId)) {
                throw new IllegalArgumentException(
                        "SELL aggressor requires taker==sellOrderId and maker==buyOrderId");
            }
        }
    }
}
