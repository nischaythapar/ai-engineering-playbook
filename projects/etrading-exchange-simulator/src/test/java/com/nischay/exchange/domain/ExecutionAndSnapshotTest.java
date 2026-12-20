package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExecutionAndSnapshotTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");

    @Test
    void rejectsIdenticalBuySellOrderAndMismatchedRoles() {
        OrderId a = OrderId.deterministic("trader-alpha", "ord-1");
        OrderId b = OrderId.deterministic("trader-beta", "ord-2");
        TradeId tid = TradeId.deterministic(1L, 10L, 0);

        assertThatThrownBy(() -> new Execution(
                tid, 1L, 10L, 0, a, a, a, a, OrderSide.BUY, PriceTicks.of(100L), Quantity.of(10L), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Execution(
                tid, 1L, 10L, 0, a, b, b, a, OrderSide.BUY, PriceTicks.of(100L), Quantity.of(10L), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Execution(
                tid, 1L, 10L, 0, a, b, a, b, OrderSide.SELL, PriceTicks.of(100L), Quantity.of(10L), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        Execution valid = new Execution(
                tid, 1L, 10L, 0, a, b, a, b, OrderSide.BUY, PriceTicks.of(100L), Quantity.of(10L), NOW
        );
        assertThat(valid.tradeId()).isEqualTo(tid);
        assertThat(valid.priceTicks()).isEqualTo(PriceTicks.of(100L));
    }

    @Test
    void computesSpreadAndRejectsCrossedBook() {
        OrderBookSnapshot twoSided = new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 42L,
                PriceTicks.of(10_050L), PriceTicks.of(10_075L),
                List.of(new BookLevelSnapshot(PriceTicks.of(10_050L), Quantity.of(60L), 1)),
                List.of(new BookLevelSnapshot(PriceTicks.of(10_075L), Quantity.of(150L), 3)),
                NOW
        );
        assertThat(twoSided.spreadTicks()).isEqualTo(25L);

        OrderBookSnapshot oneSided = new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 43L,
                PriceTicks.of(10_050L), null,
                List.of(new BookLevelSnapshot(PriceTicks.of(10_050L), Quantity.of(60L), 1)),
                List.of(),
                NOW
        );
        assertThat(oneSided.spreadTicks()).isNull();

        assertThatThrownBy(() -> new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 44L,
                PriceTicks.of(10_075L), PriceTicks.of(10_075L),
                List.of(), List.of(), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        // Unsorted bids, duplicate prices, and mismatched bestBidTicks must fail.
        assertThatThrownBy(() -> new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 45L,
                PriceTicks.of(100L), null,
                List.of(
                        new BookLevelSnapshot(PriceTicks.of(90L), Quantity.of(1L), 1),
                        new BookLevelSnapshot(PriceTicks.of(95L), Quantity.of(1L), 1)),
                List.of(), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 46L,
                PriceTicks.of(95L), null,
                List.of(
                        new BookLevelSnapshot(PriceTicks.of(95L), Quantity.of(1L), 1),
                        new BookLevelSnapshot(PriceTicks.of(95L), Quantity.of(2L), 1)),
                List.of(), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 47L,
                null, PriceTicks.of(100L),
                List.of(),
                List.of(
                        new BookLevelSnapshot(PriceTicks.of(100L), Quantity.of(1L), 1),
                        new BookLevelSnapshot(PriceTicks.of(99L), Quantity.of(1L), 1)),
                NOW
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 48L,
                PriceTicks.of(100L), null, List.of(), List.of(), NOW
        )).isInstanceOf(IllegalArgumentException.class);

        // BookLevelSnapshot totalQty < orderCount must fail.
        assertThatThrownBy(() -> new BookLevelSnapshot(PriceTicks.of(100L), Quantity.of(2L), 3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void snapshotIsImmutable() {
        List<BookLevelSnapshot> bids = new ArrayList<>();
        bids.add(new BookLevelSnapshot(PriceTicks.of(100L), Quantity.of(10L), 1));
        OrderBookSnapshot snapshot = new OrderBookSnapshot(
                Symbol.of("ACME"), 2, 1L,
                PriceTicks.of(100L), null, bids, List.of(), NOW
        );
        bids.clear();
        assertThat(snapshot.bids()).hasSize(1);
        assertThatThrownBy(() -> snapshot.bids().add(
                new BookLevelSnapshot(PriceTicks.of(99L), Quantity.of(5L), 1)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> snapshot.asks().add(
                new BookLevelSnapshot(PriceTicks.of(101L), Quantity.of(5L), 1)))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
