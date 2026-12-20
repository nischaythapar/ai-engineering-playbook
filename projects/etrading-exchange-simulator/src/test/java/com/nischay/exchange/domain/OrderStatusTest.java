package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OrderStatusTest {

    @Test
    void definesExactlyFiveCanonicalUsSpellingStates() {
        assertThat(OrderStatus.values()).containsExactly(
                OrderStatus.NEW,
                OrderStatus.PARTIALLY_FILLED,
                OrderStatus.FILLED,
                OrderStatus.CANCELED,
                OrderStatus.REJECTED
        );
    }

    @Test
    void classifiesActiveAndTerminalStatesMutuallyExclusively() {
        assertThat(OrderStatus.NEW.isActive()).isTrue();
        assertThat(OrderStatus.PARTIALLY_FILLED.isActive()).isTrue();
        assertThat(OrderStatus.NEW.isTerminal()).isFalse();
        assertThat(OrderStatus.PARTIALLY_FILLED.isTerminal()).isFalse();

        assertThat(OrderStatus.FILLED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELED.isTerminal()).isTrue();
        assertThat(OrderStatus.REJECTED.isTerminal()).isTrue();
        assertThat(OrderStatus.FILLED.isActive()).isFalse();
        assertThat(OrderStatus.CANCELED.isActive()).isFalse();
        assertThat(OrderStatus.REJECTED.isActive()).isFalse();
    }

    @Test
    void canonicalEnumsMatchDomainModelContracts() {
        assertThat(OrderType.values()).containsExactly(OrderType.LIMIT, OrderType.MARKET);
        assertThat(TimeInForce.values()).containsExactly(TimeInForce.GTC, TimeInForce.IOC);
        assertThat(InstrumentStatus.values()).containsExactly(InstrumentStatus.ACTIVE, InstrumentStatus.HALTED);
        assertThat(CancelReason.values()).containsExactly(
                CancelReason.USER_REQUESTED,
                CancelReason.NO_LIQUIDITY,
                CancelReason.UNFILLED_REMAINDER
        );
        assertThat(RejectReason.values()).containsExactly(
                RejectReason.INSTRUMENT_HALTED,
                RejectReason.INVALID_PRICE,
                RejectReason.PRICE_NOT_ALIGNED,
                RejectReason.PRICE_OUT_OF_BAND,
                RejectReason.INVALID_QUANTITY,
                RejectReason.QUANTITY_NOT_ALIGNED,
                RejectReason.MARKET_ORDER_PRICE_FORBIDDEN,
                RejectReason.LIMIT_ORDER_PRICE_REQUIRED,
                RejectReason.TIME_IN_FORCE_NOT_SUPPORTED
        );
        assertThat(EventType.values()).containsExactly(
                EventType.ORDER_ACCEPTED,
                EventType.ORDER_REJECTED,
                EventType.ORDER_PARTIALLY_FILLED,
                EventType.ORDER_FILLED,
                EventType.ORDER_CANCELED,
                EventType.TRADE_EXECUTED
        );
    }
}
