package com.nischay.exchange.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Exact boundary converter between decimal display prices and integer {@link PriceTicks}.
 * Uses {@link BigDecimal} with {@link RoundingMode#UNNECESSARY} so sub-tick fractional
 * digits fail loudly instead of rounding silently (ADR-0002, F-03).
 */
public final class TickConverter {

    private TickConverter() {
    }

    public static BigDecimal toDecimal(PriceTicks priceTicks, int tickScale) {
        Objects.requireNonNull(priceTicks, "priceTicks must not be null");
        validateTickScale(tickScale);
        return BigDecimal.valueOf(priceTicks.value(), tickScale);
    }

    public static PriceTicks toTicks(BigDecimal decimal, int tickScale) {
        Objects.requireNonNull(decimal, "decimal must not be null");
        validateTickScale(tickScale);
        if (decimal.signum() == 0) {
            return PriceTicks.of(0L); // delegates to PriceTicks to throw IllegalArgumentException
        }
        // Fast-fail before setScale(0, UNNECESSARY) to prevent huge-exponent BigInteger DoS.
        long adjustedScale = (long) decimal.scale() - tickScale;
        if (adjustedScale < -19) {
            throw new ArithmeticException("Decimal value overflows signed 64-bit long after scaling");
        }
        long intDigits = (long) decimal.precision() - adjustedScale;
        if (intDigits > 19) {
            throw new ArithmeticException("Decimal value overflows signed 64-bit long after scaling");
        }
        BigDecimal scaled = decimal.movePointRight(tickScale);
        // Ensure zero fractional remainder at tick precision (RoundingMode.UNNECESSARY).
        BigDecimal exact = scaled.setScale(0, RoundingMode.UNNECESSARY);
        long ticks = exact.longValueExact();
        return PriceTicks.of(ticks);
    }

    private static void validateTickScale(int tickScale) {
        if (tickScale < 0 || tickScale > 8) {
            throw new IllegalArgumentException("tickScale must be between 0 and 8, got: " + tickScale);
        }
    }
}
