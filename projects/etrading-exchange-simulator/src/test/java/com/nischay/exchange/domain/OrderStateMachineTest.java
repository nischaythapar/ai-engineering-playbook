package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class OrderStateMachineTest {

    private static final Instant T1 = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-20T10:00:01Z");
    private static final Instant T3 = Instant.parse("2026-12-20T10:00:02Z");
    private static final String HASH = "a".repeat(64);

    private static Order newLimit(long qty, long seq) {
        return Order.acceptNewLimit(
                OrderId.deterministic("trader-alpha", "cli-" + seq),
                1L, "trader-alpha", "cli-" + seq, HASH,
                OrderSide.BUY, PriceTicks.of(10_050L), qty, seq, T1
        );
    }

    @Test
    void partialThenFullFillPreservesAcceptedEngineSeqAndConservation() {
        Order order = newLimit(100L, 10L);
        assertThat(order.status()).isEqualTo(OrderStatus.NEW);
        assertThat(order.remainingQty()).isEqualTo(100L);

        order.applyFill(40L, 12L, T2);
        assertThat(order.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(order.filledQty()).isEqualTo(40L);
        assertThat(order.remainingQty()).isEqualTo(60L);
        assertThat(order.canceledQty()).isZero();
        assertThat(order.acceptedEngineSeq()).isEqualTo(10L);
        assertThat(order.lastEngineSeq()).isEqualTo(12L);

        order.applyFill(59L, 14L, T3);
        assertThat(order.remainingQty()).isEqualTo(1L);
        assertThat(order.acceptedEngineSeq()).isEqualTo(10L);

        order.applyFill(1L, 15L, T3);
        assertThat(order.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(order.filledQty()).isEqualTo(100L);
        assertThat(order.remainingQty()).isZero();
        assertThat(order.canceledQty()).isZero();
        assertThat(order.acceptedEngineSeq()).isEqualTo(10L);
        assertThat(order.lastEngineSeq()).isEqualTo(15L);
    }

    @Test
    void cancelAfterPartialFillConservesQuantities() {
        Order order = newLimit(100L, 10L);
        order.applyFill(40L, 12L, T2);
        order.cancel(CancelReason.USER_REQUESTED, 16L, T3);

        assertThat(order.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(order.filledQty()).isEqualTo(40L);
        assertThat(order.remainingQty()).isZero();
        assertThat(order.canceledQty()).isEqualTo(60L);
        assertThat(order.cancelReason()).isEqualTo(CancelReason.USER_REQUESTED);
        assertThat(order.acceptedEngineSeq()).isEqualTo(10L);
        assertThat(order.filledQty() + order.remainingQty() + order.canceledQty()).isEqualTo(order.originalQty());
    }

    @Test
    void rejectsIllegalTerminalTransitions() {
        Order filled = newLimit(50L, 1L);
        filled.applyFill(50L, 2L, T2);
        assertThatThrownBy(() -> filled.cancel(CancelReason.USER_REQUESTED, 3L, T3))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> filled.applyFill(1L, 3L, T3))
                .isInstanceOf(IllegalStateException.class);

        Order canceled = newLimit(50L, 4L);
        canceled.cancel(CancelReason.USER_REQUESTED, 5L, T2);
        assertThatThrownBy(() -> canceled.applyFill(10L, 6L, T3))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> canceled.cancel(CancelReason.USER_REQUESTED, 6L, T3))
                .isInstanceOf(IllegalStateException.class);

        Order rejected = Order.createRejected(
                OrderId.deterministic("trader-alpha", "rej-1"),
                1L, "trader-alpha", "rej-1", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC,
                PriceTicks.of(10L), 100L, RejectReason.PRICE_OUT_OF_BAND, 7L, T1
        );
        assertThatThrownBy(() -> rejected.applyFill(1L, 8L, T2))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rejected.cancel(CancelReason.USER_REQUESTED, 8L, T2))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsInvalidFillQuantitiesAndLeavesStateUnchanged() {
        Order order = newLimit(50L, 1L);
        assertThatThrownBy(() -> order.applyFill(0L, 2L, T2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> order.applyFill(-1L, 2L, T2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> order.applyFill(51L, 2L, T2)).isInstanceOf(IllegalArgumentException.class);
        assertThat(order.status()).isEqualTo(OrderStatus.NEW);
        assertThat(order.remainingQty()).isEqualTo(50L);
    }

    @Test
    void guardsQuantityOverflowAndLongMaxBoundaryFill() {
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "ovf-1"),
                1L, "trader-alpha", "ovf-1", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, PriceTicks.of(100L),
                Long.MAX_VALUE, Long.MAX_VALUE, 1L, 0L,
                OrderStatus.PARTIALLY_FILLED, null, null, 1L, 2L, T1, T2
        )).isInstanceOf(ArithmeticException.class);

        Order maxOrder = newLimit(Long.MAX_VALUE, 100L);
        maxOrder.applyFill(Long.MAX_VALUE - 1L, 101L, T2);
        assertThat(maxOrder.remainingQty()).isEqualTo(1L);
        maxOrder.applyFill(1L, 102L, T3);
        assertThat(maxOrder.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(maxOrder.filledQty()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void enforcesTightenedSequenceReasonAndTimeInForceInvariants() {
        // lastEngineSeq < acceptedEngineSeq
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "inv-1"),
                1L, "trader-alpha", "inv-1", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, PriceTicks.of(100L),
                10L, 0L, 10L, 0L, OrderStatus.NEW, null, null, 10L, 5L, T1, T1
        )).isInstanceOf(IllegalStateException.class);

        // stray rejectReason on non-REJECTED order
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "inv-2"),
                1L, "trader-alpha", "inv-2", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, PriceTicks.of(100L),
                10L, 0L, 10L, 0L, OrderStatus.NEW, RejectReason.PRICE_OUT_OF_BAND, null, 1L, 1L, T1, T1
        )).isInstanceOf(IllegalStateException.class);

        // stray cancelReason on FILLED order
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "inv-3"),
                1L, "trader-alpha", "inv-3", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, PriceTicks.of(100L),
                10L, 10L, 0L, 0L, OrderStatus.FILLED, null, CancelReason.USER_REQUESTED, 1L, 2L, T1, T2
        )).isInstanceOf(IllegalStateException.class);

        // wrong timeInForce on accepted LIMIT order
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "inv-4"),
                1L, "trader-alpha", "inv-4", HASH,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.IOC, PriceTicks.of(100L),
                10L, 0L, 10L, 0L, OrderStatus.NEW, null, null, 1L, 1L, T1, T1
        )).isInstanceOf(IllegalStateException.class);

        // wrong cancelReason on CANCELED MARKET order
        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "inv-5"),
                1L, "trader-alpha", "inv-5", HASH,
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, null,
                10L, 0L, 0L, 10L, OrderStatus.CANCELED, null, CancelReason.USER_REQUESTED, 1L, 1L, T1, T1
        )).isInstanceOf(IllegalStateException.class);

        // backward sequence on applyFill/cancel and null cancel reason/timestamp
        Order active = newLimit(10L, 50L);
        assertThatThrownBy(() -> active.applyFill(5L, 49L, T2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> active.cancel(CancelReason.USER_REQUESTED, 49L, T2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> active.cancel(null, 51L, T2)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> active.cancel(CancelReason.USER_REQUESTED, 51L, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectedOrderFieldsAreZeroAndExcludedFromAcceptedSum() {
        Order rejected = Order.createRejected(
                OrderId.deterministic("trader-alpha", "rej-2"),
                1L, "trader-alpha", "rej-2", HASH,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC,
                PriceTicks.of(10L), 100L, RejectReason.PRICE_OUT_OF_BAND, 9L, T1
        );
        assertThat(rejected.status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(rejected.filledQty()).isZero();
        assertThat(rejected.remainingQty()).isZero();
        assertThat(rejected.canceledQty()).isZero();
        assertThat(rejected.acceptedEngineSeq()).isNull();
        assertThat(rejected.rejectReason()).isEqualTo(RejectReason.PRICE_OUT_OF_BAND);
    }

    @Test
    void marketOrderNeverRests() {
        Order emptyBook = Order.createAcceptedMarketOutcome(
                OrderId.deterministic("trader-alpha", "mkt-1"),
                1L, "trader-alpha", "mkt-1", HASH, OrderSide.BUY, 100L, 0L, 20L, T1
        );
        assertThat(emptyBook.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(emptyBook.cancelReason()).isEqualTo(CancelReason.NO_LIQUIDITY);
        assertThat(emptyBook.canceledQty()).isEqualTo(100L);

        Order partial = Order.createAcceptedMarketOutcome(
                OrderId.deterministic("trader-alpha", "mkt-2"),
                1L, "trader-alpha", "mkt-2", HASH, OrderSide.BUY, 100L, 35L, 21L, T1
        );
        assertThat(partial.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(partial.cancelReason()).isEqualTo(CancelReason.UNFILLED_REMAINDER);
        assertThat(partial.filledQty()).isEqualTo(35L);
        assertThat(partial.canceledQty()).isEqualTo(65L);

        Order filled = Order.createAcceptedMarketOutcome(
                OrderId.deterministic("trader-alpha", "mkt-3"),
                1L, "trader-alpha", "mkt-3", HASH, OrderSide.SELL, 100L, 100L, 22L, T1
        );
        assertThat(filled.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(filled.cancelReason()).isNull();

        assertThatThrownBy(() -> Order.reconstitute(
                OrderId.deterministic("trader-alpha", "mkt-bad"),
                1L, "trader-alpha", "mkt-bad", HASH,
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, null,
                100L, 0L, 100L, 0L, OrderStatus.NEW, null, null, 23L, 23L, T1, T1
        )).isInstanceOf(IllegalStateException.class);
    }
}
