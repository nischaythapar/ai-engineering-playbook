package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nischay.exchange.domain.EventType;
import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.engine.CommandResult;
import com.nischay.exchange.engine.EngineEvent;
import com.nischay.exchange.engine.MatchingEngine;
import com.nischay.exchange.engine.OrderBook;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.SubmitOutcome;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Verifies dual recovery equivalence (full {@code order_events} journal replay vs open-order
 * fast recovery), cursor pagination stability, and transaction rollback atomicity
 * (ET-302, ET-303, ET-307 / AC-307-2).
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
class ReplayEquivalenceIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("exchange_sim")
            .withUsername("exchange_dev")
            .withPassword("exchange_test");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    ExchangeService exchangeService;

    @Autowired
    InstrumentRepository instrumentRepository;

    @Autowired
    OrderEventRepository orderEventRepository;

    @Autowired
    ExecutionRepository executionRepository;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcClient jdbcClient;

    @Test
    void fullOrderEventsJournalReplayMatchesOpenOrderFastRecovery() throws Exception {
        Symbol kite = Symbol.of("KITE");
        // Seed a mix of resting orders, partial fills, multi-level sweeps, market IOC, cancel, and rejection.
        // Note: KITE has lotSize=10, tickSize=1.
        SubmitOutcome s1 = exchangeService.submitOrder("rp-s1", "k-s1", kite,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 100L, "c1");
        exchangeService.submitOrder("rp-s2", "k-s2", kite,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 50L, "c2");
        exchangeService.submitOrder("rp-s3", "k-s3", kite,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_020L, 80L, "c3");
        exchangeService.submitOrder("rp-b1", "k-b1", kite,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 990L, 60L, "c4");
        // Partial fill on s1
        exchangeService.submitOrder("rp-b2", "k-b2", kite,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 40L, "c5");
        // Market IOC sweep remaining 60 of s1 + 10 of s2
        exchangeService.submitOrder("rp-b3", "k-b3", kite,
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, null, 70L, "c6");
        // Cancel resting ask s3 partially? No, full cancel.
        SubmitOutcome s4 = exchangeService.submitOrder("rp-s4", "k-s4", kite,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_050L, 30L, "c7");
        exchangeService.cancelOrder(s4.order().orderId(), "rp-s4", "c8");
        // Persisted rejection (lot misaligned) consumes engineSeq without mutating book.
        exchangeService.submitOrder("rp-b4", "k-b4", kite,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 990L, 15L, "c9");

        long instId = s1.order().instrumentId();
        Instrument inst = instrumentRepository.findById(instId).orElseThrow().instrument();

        // Fast recovery from open orders
        var fastEngine = exchangeService.rebuildEngineFromDb(instId);
        OrderBookSnapshot fastSnap = fastEngine.orderBook().snapshot(fastEngine.lastEngineSeq(), 50, Instant.EPOCH);

        // Full replay from append-only order_events journal ordered by (engine_seq ASC, event_index ASC)
        List<EngineEvent> events = orderEventRepository.findAllByInstrument(instId);
        assertThat(events).isNotEmpty();
        assertThat(events).allSatisfy(ev -> assertThat(ev.payloadJson()).contains("\"schemaVersion\": 1"));

        OrderBook replayBook = new OrderBook(inst);
        Map<OrderId, Order> ordersById = new HashMap<>();
        long maxSeq = 0L;
        for (EngineEvent ev : events) {
            maxSeq = Math.max(maxSeq, ev.engineSeq());
            JsonNode payload = objectMapper.readTree(ev.payloadJson());
            if (ev.eventType() == EventType.ORDER_ACCEPTED) {
                Order accepted = orderRepository.findById(ev.orderId()).orElseThrow();
                OrderSide side = OrderSide.valueOf(payload.get("side").asText());
                OrderType type = OrderType.valueOf(payload.get("type").asText());
                if (type == OrderType.LIMIT) {
                    long qty = payload.get("qty").asLong();
                    // Note: v1 ORDER_ACCEPTED schemaVersion=1 omits priceTicks; read immutable price from orders.
                    Order reconstructed = Order.acceptNewLimit(
                            ev.orderId(), instId, accepted.traderId(), accepted.clientOrderId(),
                            accepted.requestHash(), side, accepted.priceTicks(), qty,
                            ev.engineSeq(), ev.occurredAt());
                    ordersById.put(ev.orderId(), reconstructed);
                    replayBook.addRestingOrder(reconstructed);
                }
            } else if (ev.eventType() == EventType.ORDER_PARTIALLY_FILLED) {
                Order existing = ordersById.get(ev.orderId());
                if (existing != null) {
                    long newFilledQty = payload.get("filledQty").asLong();
                    long deltaQty = newFilledQty - existing.filledQty();
                    if (deltaQty > 0) {
                        existing.applyFill(deltaQty, ev.engineSeq(), ev.occurredAt());
                        replayBook.recordMakerPartialFill(existing, deltaQty);
                    }
                }
            } else if (ev.eventType() == EventType.ORDER_FILLED
                    || ev.eventType() == EventType.ORDER_CANCELED) {
                Order existing = ordersById.remove(ev.orderId());
                if (existing != null) {
                    replayBook.removeOrder(existing.orderId());
                }
            }
        }

        OrderBookSnapshot replaySnap = replayBook.snapshot(maxSeq, 50, Instant.EPOCH);
        assertThat(replaySnap.asOfEngineSeq()).isEqualTo(fastSnap.asOfEngineSeq());
        assertThat(replaySnap.bestBidTicks()).isEqualTo(fastSnap.bestBidTicks());
        assertThat(replaySnap.bestAskTicks()).isEqualTo(fastSnap.bestAskTicks());
        assertThat(replaySnap.spreadTicks()).isEqualTo(fastSnap.spreadTicks());
        assertThat(replaySnap.bids()).isEqualTo(fastSnap.bids());
        assertThat(replaySnap.asks()).isEqualTo(fastSnap.asks());
    }

    @Test
    void executionCursorPaginationHasZeroDuplicatesOrGapsAndConstraintsRejectBadRows() {
        Symbol nova = Symbol.of("NOVA");
        // Produce 6 executions on NOVA and verify keyset pagination limit=2 returns all 6 with zero dupes.
        exchangeService.submitOrder("pg-s", "pg-s1", nova,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 60L, "ps");
        for (int i = 0; i < 6; i++) {
            exchangeService.submitOrder("pg-b", "pg-b-" + i, nova,
                    OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 10L, "pb-" + i);
        }

        Set<String> seenTradeIds = new HashSet<>();
        List<Execution> collected = new ArrayList<>();
        String cursor = null;
        do {
            var page = exchangeService.getTrades(nova, cursor, 2);
            for (Execution ex : page.trades()) {
                assertThat(seenTradeIds.add(ex.tradeId().toString())).isTrue();
                collected.add(ex);
            }
            cursor = page.nextCursor();
        } while (cursor != null);

        assertThat(collected).hasSizeGreaterThanOrEqualTo(6);
        for (int i = 1; i < collected.size(); i++) {
            Execution prev = collected.get(i - 1);
            Execution curr = collected.get(i);
            boolean strictlyOlder = prev.engineSeq() > curr.engineSeq()
                    || (prev.engineSeq() == curr.engineSeq() && prev.fillIndex() > curr.fillIndex());
            assertThat(strictlyOlder).isTrue();
        }

        // Verify PostgreSQL CHECK constraint rejects invalid qty conservation row directly.
        long instId = instrumentRepository.findAll().get(0).instrument().instrumentId();
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO orders (
                    order_id, instrument_id, trader_id, client_order_id, request_hash,
                    side, order_type, price_ticks, original_qty, filled_qty,
                    remaining_qty, canceled_qty, status, accepted_engine_seq,
                    last_engine_seq, created_at, updated_at
                ) VALUES (
                    gen_random_uuid(), :instId, 'bad-ck', 'bad-ck-1', repeat('a', 64),
                    'BUY', 'LIMIT', 100, 10, 5, 10, 0, 'PARTIALLY_FILLED', 1, 1, NOW(), NOW()
                )
                """).param("instId", instId).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void fifoReplayMatchesFastRecoveryAndSubsequentMatchingOutcomes() throws Exception {
        Symbol acme = Symbol.of("ACME");

        // Multi-order FIFO book across two ask levels and one bid level with partial fills, cancels, and a rejection.
        SubmitOutcome a1 = exchangeService.submitOrder("fifo-a1", "fa-1", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 50L, "fc-1");
        SubmitOutcome a2 = exchangeService.submitOrder("fifo-a2", "fa-2", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 35L, "fc-2");
        SubmitOutcome a3 = exchangeService.submitOrder("fifo-a3", "fa-3", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 40L, "fc-3");
        SubmitOutcome a4 = exchangeService.submitOrder("fifo-a4", "fa-4", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_010L, 60L, "fc-4");
        SubmitOutcome a5 = exchangeService.submitOrder("fifo-a5", "fa-5", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 1_010L, 25L, "fc-5");

        SubmitOutcome b1 = exchangeService.submitOrder("fifo-b1", "fb-1", acme,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 990L, 45L, "fc-6");
        SubmitOutcome b2 = exchangeService.submitOrder("fifo-b2", "fb-2", acme,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 990L, 30L, "fc-7");
        SubmitOutcome b3 = exchangeService.submitOrder("fifo-b3", "fb-3", acme,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 990L, 20L, "fc-8");

        // Partial fill FIFO head a1 (50 -> 30) and cancel middle order a2.
        exchangeService.submitOrder("fifo-t1", "ft-1", acme,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 1_000L, 20L, "fc-9");
        exchangeService.cancelOrder(a2.order().orderId(), "fifo-a2", "fc-10");

        // Partial fill FIFO head b1 (45 -> 25) and cancel middle order b2.
        exchangeService.submitOrder("fifo-t2", "ft-2", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 990L, 20L, "fc-11");
        exchangeService.cancelOrder(b2.order().orderId(), "fifo-b2", "fc-12");

        // Persisted rejection (MARKET with priceTicks) consumes engineSeq without mutating book.
        exchangeService.submitOrder("fifo-rej", "fr-1", acme,
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, 990L, 10L, "fc-13");

        long instId = a1.order().instrumentId();
        var instState = instrumentRepository.findById(instId).orElseThrow();
        Instrument inst = instState.instrument();

        // 1. Fast recovery engine from persisted open orders.
        MatchingEngine fastEngine = exchangeService.rebuildEngineFromDb(instId);

        // 2. Journal replay engine using order_events + immutable creation metadata from orders
        //    (ORDER_ACCEPTED schemaVersion=1 intentionally unchanged; omits priceTicks).
        List<EngineEvent> events = orderEventRepository.findAllByInstrument(instId);
        assertThat(events).isNotEmpty();
        assertThat(events).allSatisfy(ev -> assertThat(ev.payloadJson()).contains("\"schemaVersion\": 1"));

        OrderBook replayBook = new OrderBook(inst);
        Map<OrderId, Order> ordersById = new HashMap<>();
        long maxSeq = 0L;
        for (EngineEvent ev : events) {
            maxSeq = Math.max(maxSeq, ev.engineSeq());
            JsonNode payload = objectMapper.readTree(ev.payloadJson());
            if (ev.eventType() == EventType.ORDER_ACCEPTED) {
                Order accepted = orderRepository.findById(ev.orderId()).orElseThrow();
                OrderSide side = OrderSide.valueOf(payload.get("side").asText());
                OrderType type = OrderType.valueOf(payload.get("type").asText());
                if (type == OrderType.LIMIT) {
                    long qty = payload.get("qty").asLong();
                    Order reconstructed = Order.acceptNewLimit(
                            ev.orderId(), instId, accepted.traderId(), accepted.clientOrderId(),
                            accepted.requestHash(), side, accepted.priceTicks(), qty,
                            ev.engineSeq(), ev.occurredAt());
                    ordersById.put(ev.orderId(), reconstructed);
                    replayBook.addRestingOrder(reconstructed);
                }
            } else if (ev.eventType() == EventType.ORDER_PARTIALLY_FILLED) {
                Order existing = ordersById.get(ev.orderId());
                if (existing != null) {
                    long newFilledQty = payload.get("filledQty").asLong();
                    long deltaQty = newFilledQty - existing.filledQty();
                    if (deltaQty > 0) {
                        existing.applyFill(deltaQty, ev.engineSeq(), ev.occurredAt());
                        replayBook.recordMakerPartialFill(existing, deltaQty);
                    }
                }
            } else if (ev.eventType() == EventType.ORDER_FILLED
                    || ev.eventType() == EventType.ORDER_CANCELED) {
                Order existing = ordersById.remove(ev.orderId());
                if (existing != null) {
                    replayBook.removeOrder(existing.orderId());
                }
            }
        }

        // Assert exact last_engine_seq and snapshot equivalence.
        assertThat(maxSeq).isEqualTo(instState.lastEngineSeq());
        assertThat(fastEngine.lastEngineSeq()).isEqualTo(instState.lastEngineSeq());

        OrderBookSnapshot fastSnap = fastEngine.orderBook().snapshot(fastEngine.lastEngineSeq(), 50, Instant.EPOCH);
        OrderBookSnapshot replaySnap = replayBook.snapshot(maxSeq, 50, Instant.EPOCH);
        assertThat(replaySnap).isEqualTo(fastSnap);

        // Assert exact FIFO ordering, remaining quantities, and immutable acceptedEngineSeq per level.
        assertLevelEquals(replayBook, fastEngine.orderBook(), OrderSide.SELL, 1_000L,
                List.of(a1.order().orderId(), a3.order().orderId()),
                List.of(30L, 40L),
                List.of(a1.order().acceptedEngineSeq(), a3.order().acceptedEngineSeq()));
        assertLevelEquals(replayBook, fastEngine.orderBook(), OrderSide.SELL, 1_010L,
                List.of(a4.order().orderId(), a5.order().orderId()),
                List.of(60L, 25L),
                List.of(a4.order().acceptedEngineSeq(), a5.order().acceptedEngineSeq()));
        assertLevelEquals(replayBook, fastEngine.orderBook(), OrderSide.BUY, 990L,
                List.of(b1.order().orderId(), b3.order().orderId()),
                List.of(25L, 20L),
                List.of(b1.order().acceptedEngineSeq(), b3.order().acceptedEngineSeq()));

        // 3. Feed identical subsequent commands to BOTH reconstructed engines and prove identical outcomes.
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC);
        MatchingEngine fastSim = new MatchingEngine(inst, fastEngine.orderBook(), fixedClock, fastEngine.lastEngineSeq());
        MatchingEngine replaySim = new MatchingEngine(inst, replayBook, fixedClock, maxSeq);
        String dummyHash = "b".repeat(64);

        CommandResult fastBuy = fastSim.submitLimit(
                "sim-b", "sb-1", dummyHash, OrderSide.BUY, TimeInForce.GTC, 1_010L, 85L, "sc-1");
        CommandResult replayBuy = replaySim.submitLimit(
                "sim-b", "sb-1", dummyHash, OrderSide.BUY, TimeInForce.GTC, 1_010L, 85L, "sc-1");
        assertMatchingResultEquals(replayBuy, fastBuy);
        assertThat(replayBuy.executions()).hasSize(3); // a1 (30), a3 (40), a4 (15)

        CommandResult fastSell = fastSim.submitLimit(
                "sim-s", "ss-1", dummyHash, OrderSide.SELL, TimeInForce.GTC, 990L, 35L, "sc-2");
        CommandResult replaySell = replaySim.submitLimit(
                "sim-s", "ss-1", dummyHash, OrderSide.SELL, TimeInForce.GTC, 990L, 35L, "sc-2");
        assertMatchingResultEquals(replaySell, fastSell);
        assertThat(replaySell.executions()).hasSize(2); // b1 (25), b3 (10)

        assertThat(replaySim.snapshot(50)).isEqualTo(fastSim.snapshot(50));
    }

    private static void assertLevelEquals(
            OrderBook replayBook,
            OrderBook fastBook,
            OrderSide side,
            long priceTicks,
            List<OrderId> expectedIds,
            List<Long> expectedRemaining,
            List<Long> expectedAcceptedSeqs
    ) {
        List<Order> replayOrders = replayBook.ordersAt(side, priceTicks);
        List<Order> fastOrders = fastBook.ordersAt(side, priceTicks);
        assertThat(replayOrders).extracting(Order::orderId).containsExactlyElementsOf(expectedIds);
        assertThat(fastOrders).extracting(Order::orderId).containsExactlyElementsOf(expectedIds);
        assertThat(replayOrders).extracting(Order::remainingQty).containsExactlyElementsOf(expectedRemaining);
        assertThat(fastOrders).extracting(Order::remainingQty).containsExactlyElementsOf(expectedRemaining);
        assertThat(replayOrders).extracting(Order::acceptedEngineSeq).containsExactlyElementsOf(expectedAcceptedSeqs);
        assertThat(fastOrders).extracting(Order::acceptedEngineSeq).containsExactlyElementsOf(expectedAcceptedSeqs);
    }

    private static void assertMatchingResultEquals(CommandResult actual, CommandResult expected) {
        assertThat(actual.engineSeq()).isEqualTo(expected.engineSeq());
        assertThat(actual.order().status()).isEqualTo(expected.order().status());
        assertThat(actual.order().filledQty()).isEqualTo(expected.order().filledQty());
        assertThat(actual.order().remainingQty()).isEqualTo(expected.order().remainingQty());
        assertThat(actual.order().acceptedEngineSeq()).isEqualTo(expected.order().acceptedEngineSeq());
        assertThat(actual.executions()).isEqualTo(expected.executions());
    }
}
