package com.nischay.exchange.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Deterministic seeded property-based invariant and replay-determinism suite (ET-207).
 * Uses pure JDK {@link Random} with logged fixed seed (zero extra test-framework dependencies).
 */
class MatchingEnginePropertyTest {

    private static final long SEED = 20261220L;
    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final String HASH = "e".repeat(64);
    private static final Instrument ACME = new Instrument(
            1L, Symbol.of("ACME"), "Acme Robotics Sim Corp",
            2, 1L, 1L, 100L, 1_000L, 1L, 1_000L, InstrumentStatus.ACTIVE
    );

    private record SyntheticCmd(String kind, String trader, String clientId, OrderSide side,
                                Long priceTicks, long qty, OrderId cancelTarget) {
    }

    @Test
    void holdsAllExchangeInvariantsAcross1000RandomCommands() {
        Random rng = new Random(SEED);
        MatchingEngine engine = new MatchingEngine(ACME, FIXED_CLOCK);
        List<OrderId> submittedIds = new ArrayList<>();
        Map<OrderId, Order> latestOrderState = new HashMap<>();
        long totalExecutedQty = 0L;
        long totalBuyFilled = 0L;
        long totalSellFilled = 0L;

        for (int i = 0; i < 1_000; i++) {
            int action = rng.nextInt(10);
            String trader = "t" + rng.nextInt(5);
            String clientId = "c" + i;
            OrderSide side = rng.nextBoolean() ? OrderSide.BUY : OrderSide.SELL;
            long price = 100L + rng.nextInt(12); // Tight range forces frequent crosses & sweeps
            long qty = 1L + rng.nextInt(25);

            CommandResult res;
            if (action < 5) {
                res = engine.submitLimit(trader, clientId, HASH, side, TimeInForce.GTC, price, qty, "corr-" + i);
                submittedIds.add(res.order().orderId());
            } else if (action < 8) {
                res = engine.submitMarket(trader, clientId, HASH, side, TimeInForce.IOC, null, qty, "corr-" + i);
            } else if (!submittedIds.isEmpty()) {
                OrderId target = submittedIds.get(rng.nextInt(submittedIds.size()));
                Order known = latestOrderState.get(target);
                res = engine.cancelOrder(target, known.traderId(), "corr-" + i);
            } else {
                res = engine.submitLimit(trader, clientId, HASH, side, TimeInForce.GTC, price, qty, "corr-" + i);
                submittedIds.add(res.order().orderId());
            }

            if (res.order() != null && (res.cancelOutcome() == null || res.cancelOutcome() == CancelOutcome.OK)) {
                latestOrderState.put(res.order().orderId(), res.order());
            }
            for (Order maker : res.affectedMakers()) {
                latestOrderState.put(maker.orderId(), maker);
            }
            for (Execution ex : res.executions()) {
                totalExecutedQty = Math.addExact(totalExecutedQty, ex.quantity().value());
            }

            assertBookInvariants(engine, SEED, i);
        }

        for (Order o : latestOrderState.values()) {
            assertThat(o.filledQty() + o.remainingQty() + o.canceledQty())
                    .as("seed=%d order=%s conservation", SEED, o.orderId())
                    .isEqualTo(o.originalQty());
            if (o.orderType() == OrderType.MARKET) {
                assertThat(o.status().isActive()).isFalse();
            }
            if (o.side() == OrderSide.BUY) {
                totalBuyFilled = Math.addExact(totalBuyFilled, o.filledQty());
            } else {
                totalSellFilled = Math.addExact(totalSellFilled, o.filledQty());
            }
        }
        assertThat(totalBuyFilled).isEqualTo(totalExecutedQty);
        assertThat(totalSellFilled).isEqualTo(totalExecutedQty);
    }

    @Test
    void replayDeterminismProducesBitIdenticalIdsTradesAndSnapshots() {
        List<SyntheticCmd> script = buildScript(new Random(SEED + 7L), 500);
        RunOutput first = runScript(script);
        RunOutput second = runScript(script);

        assertThat(first.executions()).isEqualTo(second.executions());
        assertThat(first.finalSnapshot()).isEqualTo(second.finalSnapshot());
        assertThat(first.lastSeq()).isEqualTo(second.lastSeq());
    }

    private record RunOutput(List<Execution> executions, OrderBookSnapshot finalSnapshot, long lastSeq) {
    }

    private static List<SyntheticCmd> buildScript(Random rng, int count) {
        List<SyntheticCmd> cmds = new ArrayList<>(count);
        List<OrderId> activeCandidates = new ArrayList<>();
        Map<OrderId, String> owners = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int action = rng.nextInt(10);
            String trader = "trader-" + rng.nextInt(4);
            String cid = "cmd-" + i;
            OrderSide side = rng.nextBoolean() ? OrderSide.BUY : OrderSide.SELL;
            long price = 100L + rng.nextInt(10);
            long qty = 1L + rng.nextInt(20);
            if (action < 6 || activeCandidates.isEmpty()) {
                cmds.add(new SyntheticCmd("LIMIT", trader, cid, side, price, qty, null));
                OrderId id = OrderId.deterministic(trader, cid);
                activeCandidates.add(id);
                owners.put(id, trader);
            } else if (action < 8) {
                cmds.add(new SyntheticCmd("MARKET", trader, cid, side, null, qty, null));
            } else {
                OrderId target = activeCandidates.get(rng.nextInt(activeCandidates.size()));
                cmds.add(new SyntheticCmd("CANCEL", owners.get(target), cid, side, null, 0L, target));
            }
        }
        return cmds;
    }

    private static RunOutput runScript(List<SyntheticCmd> cmds) {
        MatchingEngine engine = new MatchingEngine(ACME, FIXED_CLOCK);
        List<Execution> allExecutions = new ArrayList<>();
        for (int i = 0; i < cmds.size(); i++) {
            SyntheticCmd cmd = cmds.get(i);
            CommandResult res = switch (cmd.kind()) {
                case "LIMIT" -> engine.submitLimit(cmd.trader(), cmd.clientId(), HASH, cmd.side(),
                        TimeInForce.GTC, cmd.priceTicks(), cmd.qty(), "replay-" + i);
                case "MARKET" -> engine.submitMarket(cmd.trader(), cmd.clientId(), HASH, cmd.side(),
                        TimeInForce.IOC, null, cmd.qty(), "replay-" + i);
                default -> engine.cancelOrder(cmd.cancelTarget(), cmd.trader(), "replay-" + i);
            };
            allExecutions.addAll(res.executions());
        }
        return new RunOutput(allExecutions, engine.snapshot(50), engine.lastEngineSeq());
    }

    private static void assertBookInvariants(MatchingEngine engine, long seed, int step) {
        OrderBook book = engine.orderBook();
        assertThat(book.isCrossed()).as("seed=%d step=%d crossed book", seed, step).isFalse();

        OrderBookSnapshot snap = engine.snapshot(50);
        for (Order resting : book.allRestingOrders()) {
            assertThat(resting.orderType()).as("seed=%d step=%d MARKET must never rest", seed, step)
                    .isEqualTo(OrderType.LIMIT);
            assertThat(resting.status().isActive()).isTrue();
            assertThat(resting.remainingQty()).isPositive();
            // Verify strict ascending acceptedEngineSeq within each resting price level.
            List<Order> levelOrders = book.ordersAt(resting.side(), resting.priceTicks().value());
            for (int j = 1; j < levelOrders.size(); j++) {
                assertThat(levelOrders.get(j).acceptedEngineSeq())
                        .as("seed=%d step=%d FIFO monotonicity", seed, step)
                        .isGreaterThan(levelOrders.get(j - 1).acceptedEngineSeq());
            }
        }
        assertThat(snap.asOfEngineSeq()).isEqualTo(engine.lastEngineSeq());
        for (var level : snap.bids()) {
            var orders = book.ordersAt(OrderSide.BUY, level.priceTicks().value());
            assertThat(orders).hasSize(level.orderCount());
            long sum = orders.stream().mapToLong(Order::remainingQty).sum();
            assertThat(sum).isEqualTo(level.totalQty().value());
        }
        for (var level : snap.asks()) {
            var orders = book.ordersAt(OrderSide.SELL, level.priceTicks().value());
            assertThat(orders).hasSize(level.orderCount());
            long sum = orders.stream().mapToLong(Order::remainingQty).sum();
            assertThat(sum).isEqualTo(level.totalQty().value());
        }
    }
}
