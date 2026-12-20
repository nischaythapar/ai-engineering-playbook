package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class InstrumentTest {

    private static Instrument acme(InstrumentStatus status) {
        return new Instrument(1L, Symbol.of("ACME"), "Acme Robotics Sim Corp",
                2, 1L, 1L, 100L, 1_000_000L, 1L, 100_000L, status);
    }

    private static Instrument nova() {
        return new Instrument(2L, Symbol.of("NOVA"), "Nova Grid Energy Sim",
                2, 5L, 1L, 500L, 500_000L, 1L, 100_000L, InstrumentStatus.ACTIVE);
    }

    private static Instrument kite() {
        return new Instrument(3L, Symbol.of("KITE"), "Kite Transit Sim Ltd",
                3, 1L, 10L, 1_000L, 5_000_000L, 10L, 1_000_000L, InstrumentStatus.ACTIVE);
    }

    @Test
    void rejectsInvalidDefinitions() {
        assertThatThrownBy(() -> new Instrument(0L, Symbol.of("ACME"), "Acme",
                2, 1L, 1L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                9, 1L, 1L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 0L, 1L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 1L, 0L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 1L, 1L, 2000L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("NOVA"), "Nova",
                2, 5L, 1L, 502L, 5000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 1L, 1L, 100L, 1000L, 50L, 10L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 1L, 1L, 100L, 1000L, 1L, 100L, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Instrument(1L, null, "Acme",
                2, 1L, 1L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), " ",
                2, 1L, 1L, 100L, 1000L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("ACME"), "Acme",
                2, 1L, 10L, 100L, 1000L, 5L, 15L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Instrument(1L, Symbol.of("NOVA"), "Nova",
                2, 5L, 1L, 500L, 5003L, 1L, 100L, InstrumentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void novaAcceptsAlignedTick() {
        assertThat(nova().validateOrder(OrderType.LIMIT, TimeInForce.GTC, 505L, 10L)).isEmpty();
        assertThat(kite().validateOrder(OrderType.LIMIT, TimeInForce.GTC, 1_500L, 20L)).isEmpty();
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.MARKET, TimeInForce.IOC, null, 10L))
                .isEmpty();
    }

    @Test
    void rejectsMisalignedTickAndLot() {
        assertThat(nova().validateOrder(OrderType.LIMIT, TimeInForce.GTC, 503L, 10L))
                .contains(RejectReason.PRICE_NOT_ALIGNED);
        assertThat(kite().validateOrder(OrderType.LIMIT, TimeInForce.GTC, 1_500L, 15L))
                .contains(RejectReason.QUANTITY_NOT_ALIGNED);
    }

    @Test
    void rejectsRuleViolations() {
        assertThat(acme(InstrumentStatus.HALTED).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 100L, 10L))
                .contains(RejectReason.INSTRUMENT_HALTED);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.MARKET, TimeInForce.IOC, 100L, 10L))
                .contains(RejectReason.MARKET_ORDER_PRICE_FORBIDDEN);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, null, 10L))
                .contains(RejectReason.LIMIT_ORDER_PRICE_REQUIRED);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.IOC, 100L, 10L))
                .contains(RejectReason.TIME_IN_FORCE_NOT_SUPPORTED);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.MARKET, TimeInForce.GTC, null, 10L))
                .contains(RejectReason.TIME_IN_FORCE_NOT_SUPPORTED);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 0L, 10L))
                .contains(RejectReason.INVALID_PRICE);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 50L, 10L))
                .contains(RejectReason.PRICE_OUT_OF_BAND);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 2_000_000L, 10L))
                .contains(RejectReason.PRICE_OUT_OF_BAND);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 100L, 0L))
                .contains(RejectReason.INVALID_QUANTITY);
        assertThat(acme(InstrumentStatus.ACTIVE).validateOrder(OrderType.LIMIT, TimeInForce.GTC, 100L, 200_000L))
                .contains(RejectReason.INVALID_QUANTITY);
    }
}
