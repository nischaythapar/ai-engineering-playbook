package com.nischay.exchange.domain;

/**
 * Exact positive integer order or execution quantity in instrument lots (signed 64-bit {@code long}).
 * Arithmetic uses {@link Math#addExact(long, long)} to prevent silent overflow (ADR-0002).
 */
public record Quantity(long value) implements Comparable<Quantity> {

    public Quantity {
        if (value <= 0) {
            throw new IllegalArgumentException("quantity must be > 0, got: " + value);
        }
    }

    public static Quantity of(long value) {
        return new Quantity(value);
    }

    public Quantity plus(Quantity other) {
        return new Quantity(Math.addExact(this.value, other.value));
    }

    @Override
    public int compareTo(Quantity other) {
        return Long.compare(this.value, other.value);
    }

    @Override
    public String toString() {
        return Long.toString(value);
    }
}
