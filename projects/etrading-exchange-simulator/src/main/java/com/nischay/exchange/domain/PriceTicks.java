package com.nischay.exchange.domain;

/**
 * Exact positive integer price expressed in instrument ticks (signed 64-bit {@code long}).
 * Never use floating-point types for financial prices (ADR-0002).
 */
public record PriceTicks(long value) implements Comparable<PriceTicks> {

    public PriceTicks {
        if (value <= 0) {
            throw new IllegalArgumentException("priceTicks must be > 0, got: " + value);
        }
    }

    public static PriceTicks of(long value) {
        return new PriceTicks(value);
    }

    @Override
    public int compareTo(PriceTicks other) {
        return Long.compare(this.value, other.value);
    }

    @Override
    public String toString() {
        return Long.toString(value);
    }
}
