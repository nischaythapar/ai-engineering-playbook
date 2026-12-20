package com.nischay.exchange.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Symbol;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OrderBookTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final String HASH = "c".repeat(64);
    private static final Instrument ACME = new Instrument(
            1L, Symbol.of("ACME"), "Acme Robotics Sim Corp",
            2, 1L, 1L, 100L, 1_000_000L, 1L, 100_000L, InstrumentStatus.ACTIVE
    );

    private static Order limit(String clientId, OrderSide side, long price, long qty, long seq) {
        return Order.acceptNewLimit(
                OrderId.deterministic("trader-alpha", clientId),
                1L, "trader-alpha", clientId, HASH,
                side, PriceTicks.of(price), qty, seq, NOW
        );
    }

    @Test
    void ordersBidsDescAndAsksAsc() {
        OrderBook book = new OrderBook(ACME);
        book.addRestingOrder(limit("b1", OrderSide.BUY, 100L, 10L, 1L));
        book.addRestingOrder(limit("b2", OrderSide.BUY, 105L, 20L, 2L));
        book.addRestingOrder(limit("a1", OrderSide.SELL, 110L, 15L, 3L));
        book.addRestingOrder(limit("a2", OrderSide.SELL, 108L, 25L, 4L));

        assertThat(book.bestBidTicks()).isEqualTo(PriceTicks.of(105L));
        assertThat(book.bestAskTicks()).isEqualTo(PriceTicks.of(108L));
        assertThat(book.isCrossed()).isFalse();

        OrderBookSnapshot snap = book.snapshot(4L, 10, NOW);
        assertThat(snap.bids()).extracting(l -> l.priceTicks().value()).containsExactly(105L, 100L);
        assertThat(snap.asks()).extracting(l -> l.priceTicks().value()).containsExactly(108L, 110L);
        assertThat(snap.spreadTicks()).isEqualTo(3L);
    }

    @Test
    void removesEmptyPriceLevelsAndRejectsDuplicates() {
        OrderBook book = new OrderBook(ACME);
        Order o1 = limit("o1", OrderSide.BUY, 100L, 10L, 1L);
        book.addRestingOrder(o1);

        assertThatThrownBy(() -> book.addRestingOrder(limit("o1", OrderSide.BUY, 100L, 10L, 2L)))
                .isInstanceOf(IllegalStateException.class);

        book.removeOrder(o1.orderId());
        assertThat(book.bidLevelCount()).isZero();
        assertThat(book.totalRestingOrders()).isZero();
        assertThat(book.bestBidTicks()).isNull();
    }

    @Test
    void respectsSnapshotDepth() {
        OrderBook book = new OrderBook(ACME);
        for (int i = 0; i < 20; i++) {
            book.addRestingOrder(limit("b" + i, OrderSide.BUY, 100L + i, 10L, i + 1L));
            book.addRestingOrder(limit("a" + i, OrderSide.SELL, 200L + i, 10L, i + 21L));
        }

        OrderBookSnapshot snap = book.snapshot(40L, 5, NOW);
        assertThat(snap.bids()).hasSize(5);
        assertThat(snap.asks()).hasSize(5);
        assertThat(snap.bids().get(0).priceTicks()).isEqualTo(PriceTicks.of(119L));
        assertThat(snap.asks().get(0).priceTicks()).isEqualTo(PriceTicks.of(200L));
    }
}
