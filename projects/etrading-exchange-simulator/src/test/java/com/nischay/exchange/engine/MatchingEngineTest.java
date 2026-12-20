package com.nischay.exchange.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.CancelReason;
import com.nischay.exchange.domain.EventType;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.RejectReason;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MatchingEngineTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final String HASH = "d".repeat(64);

    private static Instrument acme(InstrumentStatus status) {
        return new Instrument(
                1L, Symbol.of("ACME"), "Acme Robotics Sim Corp",
                2, 1L, 1L, 100L, 1_000_000L, 1L, 100_000L, status
        );
    }

    @Test
    void executesAtMakerPriceWithPriceImprovement() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        engine.submitLimit("trader-seller", "s1", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 100L, "c1");

        CommandResult res = engine.submitLimit(
                "trader-buyer", "b1", HASH, OrderSide.BUY, TimeInForce.GTC, 105L, 100L, "c2");

        assertThat(res.order().status()).isEqualTo(OrderStatus.FILLED);
        assertThat(res.executions()).hasSize(1);
        assertThat(res.executions().get(0).priceTicks()).isEqualTo(PriceTicks.of(100L));
        assertThat(res.executions().get(0).quantity().value()).isEqualTo(100L);
        assertThat(engine.orderBook().totalRestingOrders()).isZero();
        assertThat(engine.orderBook().askLevelCount()).isZero();
    }

    @Test
    void multiLevelSweepAndRestRemainder() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        engine.submitLimit("s1", "o1", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 40L, "c1");
        engine.submitLimit("s2", "o2", HASH, OrderSide.SELL, TimeInForce.GTC, 102L, 35L, "c2");
        engine.submitLimit("s3", "o3", HASH, OrderSide.SELL, TimeInForce.GTC, 110L, 50L, "c3");

        CommandResult res = engine.submitLimit(
                "b1", "b1", HASH, OrderSide.BUY, TimeInForce.GTC, 105L, 100L, "c4");

        assertThat(res.executions()).hasSize(2);
        assertThat(res.executions().get(0).priceTicks()).isEqualTo(PriceTicks.of(100L));
        assertThat(res.executions().get(0).quantity().value()).isEqualTo(40L);
        assertThat(res.executions().get(1).priceTicks()).isEqualTo(PriceTicks.of(102L));
        assertThat(res.executions().get(1).quantity().value()).isEqualTo(35L);
        assertThat(res.order().status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(res.order().remainingQty()).isEqualTo(25L);
        assertThat(engine.orderBook().bestBidTicks()).isEqualTo(PriceTicks.of(105L));
        assertThat(engine.orderBook().bestAskTicks()).isEqualTo(PriceTicks.of(110L));
    }

    @Test
    void equalTimestampFifoPriorityAndMakerSeqImmutability() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        CommandResult a = engine.submitLimit("s", "a", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 50L, "c1");
        CommandResult b = engine.submitLimit("s", "b", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 50L, "c2");
        CommandResult c = engine.submitLimit("s", "c", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 50L, "c3");

        CommandResult fill = engine.submitLimit("buyer", "buy1", HASH, OrderSide.BUY, TimeInForce.GTC, 100L, 70L, "c4");
        assertThat(fill.executions()).hasSize(2);
        assertThat(fill.executions().get(0).makerOrderId()).isEqualTo(a.order().orderId());
        assertThat(fill.executions().get(1).makerOrderId()).isEqualTo(b.order().orderId());

        assertThat(engine.orderBook().findOrder(a.order().orderId())).isEmpty();
        var bAfter = engine.orderBook().findOrder(b.order().orderId()).orElseThrow();
        assertThat(bAfter.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(bAfter.remainingQty()).isEqualTo(30L);
        assertThat(bAfter.acceptedEngineSeq()).isEqualTo(b.order().acceptedEngineSeq());
        assertThat(engine.orderBook().findOrder(c.order().orderId()).orElseThrow().remainingQty()).isEqualTo(50L);
    }

    @Test
    void marketOrderFullPartialAndEmptyBookSemantics() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);

        CommandResult empty = engine.submitMarket("b", "m1", HASH, OrderSide.BUY, TimeInForce.IOC, null, 100L, "c1");
        assertThat(empty.order().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(empty.order().cancelReason()).isEqualTo(CancelReason.NO_LIQUIDITY);
        assertThat(empty.order().canceledQty()).isEqualTo(100L);
        assertThat(engine.orderBook().totalRestingOrders()).isZero();

        engine.submitLimit("s", "s1", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 30L, "c2");
        CommandResult partial = engine.submitMarket("b", "m2", HASH, OrderSide.BUY, TimeInForce.IOC, null, 100L, "c3");
        assertThat(partial.order().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(partial.order().cancelReason()).isEqualTo(CancelReason.UNFILLED_REMAINDER);
        assertThat(partial.order().filledQty()).isEqualTo(30L);
        assertThat(partial.order().canceledQty()).isEqualTo(70L);
        assertThat(engine.orderBook().totalRestingOrders()).isZero();

        engine.submitLimit("s", "s2", HASH, OrderSide.SELL, TimeInForce.GTC, 101L, 50L, "c4");
        CommandResult full = engine.submitMarket("b", "m3", HASH, OrderSide.BUY, TimeInForce.IOC, null, 50L, "c5");
        assertThat(full.order().status()).isEqualTo(OrderStatus.FILLED);
        assertThat(full.order().filledQty()).isEqualTo(50L);
        assertThat(engine.orderBook().totalRestingOrders()).isZero();
    }

    @Test
    void cancelUpdatesBookEnforcesOwnershipAndLosesPriorityOnResubmit() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        CommandResult a = engine.submitLimit("alpha", "a", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 40L, "c1");
        CommandResult b = engine.submitLimit("beta", "b", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 40L, "c2");

        CommandResult denied = engine.cancelOrder(a.order().orderId(), "beta", "c3");
        assertThat(denied.cancelOutcome()).isEqualTo(CancelOutcome.ACCESS_DENIED);
        assertThat(engine.orderBook().containsOrder(a.order().orderId())).isTrue();

        CommandResult canceled = engine.cancelOrder(a.order().orderId(), "alpha", "c4");
        assertThat(canceled.cancelOutcome()).isEqualTo(CancelOutcome.OK);
        assertThat(canceled.order().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(canceled.order().cancelReason()).isEqualTo(CancelReason.USER_REQUESTED);

        CommandResult repeat = engine.cancelOrder(a.order().orderId(), "alpha", "c5");
        assertThat(repeat.cancelOutcome()).isEqualTo(CancelOutcome.NOT_FOUND);

        CommandResult c = engine.submitLimit("alpha", "c", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 40L, "c6");
        var fifo = engine.orderBook().ordersAt(OrderSide.SELL, 100L);
        assertThat(fifo).extracting(o -> o.orderId()).containsExactly(b.order().orderId(), c.order().orderId());
    }

    @Test
    void haltedInstrumentRejectionConsumesEngineSeqAndLeavesBookUntouched() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.HALTED), FIXED_CLOCK);
        CommandResult res = engine.submitLimit("alpha", "r1", HASH, OrderSide.BUY, TimeInForce.GTC, 100L, 10L, "c1");

        assertThat(res.order().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(res.order().rejectReason()).isEqualTo(RejectReason.INSTRUMENT_HALTED);
        assertThat(res.engineSeq()).isEqualTo(1L);
        assertThat(engine.lastEngineSeq()).isEqualTo(1L);
        assertThat(res.events()).hasSize(1);
        assertThat(res.events().get(0).eventType()).isEqualTo(EventType.ORDER_REJECTED);
        assertThat(res.events().get(0).payloadJson()).contains("\"schemaVersion\":1");
        assertThat(engine.orderBook().totalRestingOrders()).isZero();
    }

    @Test
    void allowsSelfMatchInV1WithDistinctOrderIds() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        CommandResult sell = engine.submitLimit("same-trader", "s1", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 25L, "c1");
        CommandResult buy = engine.submitLimit("same-trader", "b1", HASH, OrderSide.BUY, TimeInForce.GTC, 100L, 25L, "c2");

        assertThat(buy.executions()).hasSize(1);
        assertThat(buy.executions().get(0).buyOrderId()).isNotEqualTo(sell.order().orderId());
        assertThat(buy.executions().get(0).sellOrderId()).isEqualTo(sell.order().orderId());
    }

    @Test
    void stagedDeltaRollbackRestoresExactFifoOrderQuantitiesAndSeq() {
        MatchingEngine engine = new MatchingEngine(acme(InstrumentStatus.ACTIVE), FIXED_CLOCK);
        engine.submitLimit("s", "s1", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 40L, "c1");
        engine.submitLimit("s", "s2", HASH, OrderSide.SELL, TimeInForce.GTC, 100L, 60L, "c2");

        OrderBookSnapshot before = engine.snapshot(10);
        long seqBefore = engine.lastEngineSeq();

        CommandResult sweep = engine.submitLimit("b", "b1", HASH, OrderSide.BUY, TimeInForce.GTC, 105L, 70L, "c3");
        assertThat(sweep.executions()).hasSize(2);
        sweep.stagedDelta().rollback();

        assertThat(engine.lastEngineSeq()).isEqualTo(seqBefore);
        assertThat(engine.snapshot(10)).isEqualTo(before);
        var fifo = engine.orderBook().ordersAt(OrderSide.SELL, 100L);
        assertThat(fifo).extracting(o -> o.clientOrderId()).containsExactly("s1", "s2");
        assertThat(fifo).extracting(o -> o.remainingQty()).containsExactly(40L, 60L);
        assertThat(fifo).extracting(o -> o.filledQty()).containsExactly(0L, 0L);

        // Also verify cancel rollback restores exact FIFO slot (index 0).
        OrderId s1Id = OrderId.deterministic("s", "s1");
        CommandResult cancel = engine.cancelOrder(s1Id, "s", "c4");
        cancel.stagedDelta().rollback();
        assertThat(engine.lastEngineSeq()).isEqualTo(seqBefore);
        assertThat(engine.orderBook().ordersAt(OrderSide.SELL, 100L))
                .extracting(o -> o.clientOrderId()).containsExactly("s1", "s2");

        // Double rollback and commit-after-rollback must throw.
        assertThatThrownBy(() -> cancel.stagedDelta().rollback())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cancel.stagedDelta().commit())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void validationRejectionsAndStagedDeltaDoubleCommitGuard() {
        Instrument nova = new Instrument(
                2L, Symbol.of("NOVA"), "Nova Grid Energy Sim",
                2, 5L, 1L, 500L, 500_000L, 1L, 100_000L, InstrumentStatus.ACTIVE
        );
        MatchingEngine engine = new MatchingEngine(nova, FIXED_CLOCK);

        // Syntactic quantity <= 0 throws IAE without consuming engineSeq.
        assertThatThrownBy(() -> engine.submitLimit(
                "alpha", "bad-qty", HASH, OrderSide.BUY, TimeInForce.GTC, 500L, 0L, "c0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> engine.submitMarket(
                "alpha", "bad-mkt-qty", HASH, OrderSide.BUY, TimeInForce.IOC, null, -5L, "c0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(engine.lastEngineSeq()).isZero();

        // Domain rejections return REJECTED consuming engineSeq.
        CommandResult misaligned = engine.submitLimit(
                "alpha", "r-tick", HASH, OrderSide.BUY, TimeInForce.GTC, 503L, 10L, "c1");
        assertThat(misaligned.order().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(misaligned.order().rejectReason()).isEqualTo(RejectReason.PRICE_NOT_ALIGNED);

        CommandResult mktWithPrice = engine.submitMarket(
                "alpha", "r-mkt-px", HASH, OrderSide.BUY, TimeInForce.IOC, 500L, 10L, "c2");
        assertThat(mktWithPrice.order().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(mktWithPrice.order().rejectReason()).isEqualTo(RejectReason.MARKET_ORDER_PRICE_FORBIDDEN);

        CommandResult limitMissingPrice = engine.submitLimit(
                "alpha", "r-lim-px", HASH, OrderSide.BUY, TimeInForce.GTC, null, 10L, "c3");
        assertThat(limitMissingPrice.order().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(limitMissingPrice.order().rejectReason()).isEqualTo(RejectReason.LIMIT_ORDER_PRICE_REQUIRED);

        CommandResult wrongTif = engine.submitLimit(
                "alpha", "r-tif", HASH, OrderSide.BUY, TimeInForce.IOC, 500L, 10L, "c4");
        assertThat(wrongTif.order().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(wrongTif.order().rejectReason()).isEqualTo(RejectReason.TIME_IN_FORCE_NOT_SUPPORTED);

        // Double commit on StagedDelta must throw.
        misaligned.stagedDelta().commit();
        assertThatThrownBy(() -> misaligned.stagedDelta().commit())
                .isInstanceOf(IllegalStateException.class);
    }
}
