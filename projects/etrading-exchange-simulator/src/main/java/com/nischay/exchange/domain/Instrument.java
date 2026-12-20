package com.nischay.exchange.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable tradable instrument definition enforcing tick-size, lot-size, price-band,
 * and quantity-bound validation rules (PRD FR-INST-2, ADR-0002, F-03).
 */
public record Instrument(
        long instrumentId,
        Symbol symbol,
        String name,
        int tickScale,
        long tickSizeTicks,
        long lotSize,
        long minPriceTicks,
        long maxPriceTicks,
        long minQuantity,
        long maxQuantity,
        InstrumentStatus status
) {

    public Instrument {
        if (instrumentId <= 0) {
            throw new IllegalArgumentException("instrumentId must be > 0, got: " + instrumentId);
        }
        Objects.requireNonNull(symbol, "symbol must not be null");
        Objects.requireNonNull(name, "name must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (tickScale < 0 || tickScale > 8) {
            throw new IllegalArgumentException("tickScale must be between 0 and 8, got: " + tickScale);
        }
        if (tickSizeTicks <= 0) {
            throw new IllegalArgumentException("tickSizeTicks must be > 0, got: " + tickSizeTicks);
        }
        if (lotSize <= 0) {
            throw new IllegalArgumentException("lotSize must be > 0, got: " + lotSize);
        }
        if (minPriceTicks <= 0) {
            throw new IllegalArgumentException("minPriceTicks must be > 0, got: " + minPriceTicks);
        }
        if (maxPriceTicks < minPriceTicks) {
            throw new IllegalArgumentException(
                    "maxPriceTicks (" + maxPriceTicks + ") must be >= minPriceTicks (" + minPriceTicks + ")");
        }
        // Guarantees absolute modulo (priceTicks % tickSizeTicks) and offset modulo agree (F-03).
        if (minPriceTicks % tickSizeTicks != 0) {
            throw new IllegalArgumentException(
                    "minPriceTicks (" + minPriceTicks + ") must be aligned to tickSizeTicks (" + tickSizeTicks + ")");
        }
        if (maxPriceTicks % tickSizeTicks != 0) {
            throw new IllegalArgumentException(
                    "maxPriceTicks (" + maxPriceTicks + ") must be aligned to tickSizeTicks (" + tickSizeTicks + ")");
        }
        if (minQuantity <= 0) {
            throw new IllegalArgumentException("minQuantity must be > 0, got: " + minQuantity);
        }
        if (maxQuantity < minQuantity) {
            throw new IllegalArgumentException(
                    "maxQuantity (" + maxQuantity + ") must be >= minQuantity (" + minQuantity + ")");
        }
        if (minQuantity % lotSize != 0 || maxQuantity % lotSize != 0) {
            throw new IllegalArgumentException(
                    "minQuantity/maxQuantity must be aligned to lotSize (" + lotSize + ")");
        }
        Objects.requireNonNull(status, "status must not be null");
    }

    /**
     * Validates an order intent against this instrument's trading rules.
     *
     * @return empty if valid, or the deterministic {@link RejectReason} if invalid
     */
    public Optional<RejectReason> validateOrder(
            OrderType orderType,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity
    ) {
        Objects.requireNonNull(orderType, "orderType must not be null");
        Objects.requireNonNull(timeInForce, "timeInForce must not be null");

        if (status == InstrumentStatus.HALTED) {
            return Optional.of(RejectReason.INSTRUMENT_HALTED);
        }

        if (orderType == OrderType.MARKET) {
            if (timeInForce != TimeInForce.IOC) {
                return Optional.of(RejectReason.TIME_IN_FORCE_NOT_SUPPORTED);
            }
            if (priceTicks != null) {
                return Optional.of(RejectReason.MARKET_ORDER_PRICE_FORBIDDEN);
            }
        } else {
            if (timeInForce != TimeInForce.GTC) {
                return Optional.of(RejectReason.TIME_IN_FORCE_NOT_SUPPORTED);
            }
            if (priceTicks == null) {
                return Optional.of(RejectReason.LIMIT_ORDER_PRICE_REQUIRED);
            }
            if (priceTicks <= 0) {
                return Optional.of(RejectReason.INVALID_PRICE);
            }
            if (priceTicks < minPriceTicks || priceTicks > maxPriceTicks) {
                return Optional.of(RejectReason.PRICE_OUT_OF_BAND);
            }
            if ((priceTicks - minPriceTicks) % tickSizeTicks != 0) {
                return Optional.of(RejectReason.PRICE_NOT_ALIGNED);
            }
        }

        if (quantity <= 0 || quantity < minQuantity || quantity > maxQuantity) {
            return Optional.of(RejectReason.INVALID_QUANTITY);
        }
        if (quantity % lotSize != 0) {
            return Optional.of(RejectReason.QUANTITY_NOT_ALIGNED);
        }

        return Optional.empty();
    }
}
