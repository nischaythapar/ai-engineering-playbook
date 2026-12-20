package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.engine.EngineEvent;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.OrderCursor;
import com.nischay.exchange.service.SubmitOutcome;
import com.nischay.exchange.service.TradeCursor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for ET-302 ({@code AC-302-1}, {@code AC-302-2}, and {@code OrderCursor}
 * concurrent pagination stability over 150+ rows against real PostgreSQL 16).
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
class ExecutionRepositoryIT {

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
    OrderRepository orderRepository;

    @Autowired
    ExecutionRepository executionRepository;

    @Autowired
    OrderEventRepository orderEventRepository;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcClient jdbcClient;

    @Test
    void cursorPaginationStable() throws Exception {
        Symbol acme = Symbol.of("ACME");

        // Seed 150 executions on ACME via real matching (1 resting SELL 165 matched by 150 BUYs).
        exchangeService.submitOrder("et302-s", "et302-s-1", acme,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 165L, "et302-cs");

        Set<String> baselineTradeIds = new HashSet<>();
        long maxBaselineSeq = 0L;
        for (int i = 0; i < 150; i++) {
            SubmitOutcome fill = exchangeService.submitOrder("et302-b", "et302-b-" + i, acme,
                    OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 1L, "et302-cb-" + i);
            assertThat(fill.fills()).hasSize(1);
            Execution ex = fill.fills().get(0);
            baselineTradeIds.add(ex.tradeId().toString());
            maxBaselineSeq = Math.max(maxBaselineSeq, ex.engineSeq());
        }
        assertThat(baselineTradeIds).hasSize(150);

        CountDownLatch startInserts = new CountDownLatch(1);
        CountDownLatch firstNewCommitted = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Set<String>> writerFuture = pool.submit(() -> {
            assertThat(startInserts.await(5, TimeUnit.SECONDS)).isTrue();
            Set<String> inserted = new HashSet<>();
            for (int i = 150; i < 165; i++) {
                SubmitOutcome fill = exchangeService.submitOrder("et302-b", "et302-b-" + i, acme,
                        OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 1L, "et302-cb-" + i);
                inserted.add(fill.fills().get(0).tradeId().toString());
                if (i == 150) {
                    firstNewCommitted.countDown();
                }
            }
            return inserted;
        });

        List<Execution> collected = new ArrayList<>();
        Set<String> seenTradeIds = new HashSet<>();
        try {
            // Page 1 (limit=50) before concurrent inserts begin.
            var page1 = exchangeService.getTrades(acme, null, 50);
            assertThat(page1.trades()).hasSize(50);
            assertThat(page1.nextCursor()).isNotNull();
            for (Execution ex : page1.trades()) {
                assertThat(seenTradeIds.add(ex.tradeId().toString())).isTrue();
                collected.add(ex);
            }

            // Trigger concurrent inserts and wait deterministically until at least one newer trade commits.
            startInserts.countDown();
            assertThat(firstNewCommitted.await(5, TimeUnit.SECONDS)).isTrue();

            // Traverse remaining pages with limit=50 to termination.
            String cursor = page1.nextCursor();
            int pages = 1;
            while (cursor != null) {
                var page = exchangeService.getTrades(acme, cursor, 50);
                pages++;
                for (Execution ex : page.trades()) {
                    assertThat(seenTradeIds.add(ex.tradeId().toString())).isTrue();
                    collected.add(ex);
                }
                cursor = page.nextCursor();
            }
            assertThat(pages).isGreaterThanOrEqualTo(3);

            Set<String> newTradeIds = writerFuture.get(10, TimeUnit.SECONDS);
            assertThat(newTradeIds).hasSize(15);

            // Every single one of the 150 baseline executions returned exactly once (no skips/dupes).
            assertThat(seenTradeIds).containsAll(baselineTradeIds);
            assertThat(collected).hasSize(seenTradeIds.size());

            // Strict descending (engine_seq DESC, fill_index DESC) order across the entire traversal.
            for (int i = 1; i < collected.size(); i++) {
                Execution prev = collected.get(i - 1);
                Execution curr = collected.get(i);
                boolean strictlyOlder = prev.engineSeq() > curr.engineSeq()
                        || (prev.engineSeq() == curr.engineSeq() && prev.fillIndex() > curr.fillIndex());
                assertThat(strictlyOlder).isTrue();
            }

            // Moving-dataset semantics: fresh page 1 immediately sees the newly committed trades at the top.
            var freshPage1 = exchangeService.getTrades(acme, null, 50);
            assertThat(freshPage1.trades().get(0).engineSeq()).isGreaterThan(maxBaselineSeq);
            assertThat(freshPage1.trades().stream().map(e -> e.tradeId().toString()).toList())
                    .containsAll(newTradeIds);

            // Regression: documented max API page size (limit=200 -> internal fetch limit+1 = 201) succeeds.
            var maxPage = exchangeService.getTrades(acme, null, 200);
            assertThat(maxPage.trades()).hasSize(165);
            assertThat(maxPage.nextCursor()).isNull();
        } finally {
            startInserts.countDown();
            pool.shutdownNow();
        }

        // Malformed / invalid TradeCursor tokens rejected cleanly.
        assertThatThrownBy(() -> TradeCursor.decode("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeCursor.decode("!!!not-base64!!!")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeCursor.decode(b64("no-colon"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeCursor.decode(b64("0:0"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeCursor.decode(b64("10:-1"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void concurrentOrderCursorPaginationAndTieBreaker() throws Exception {
        long acmeInstId = jdbcClient.sql("SELECT instrument_id FROM instruments WHERE symbol = 'ACME'")
                .query(Long.class).single();
        String traderId = "pag-order-trader";
        Instant baseTs = Instant.parse("2026-01-01T12:00:00Z");

        // Seed 150 orders: first 50 share 10 identical timestamps (5 orders per timestamp -> tests order_id DESC tie-breaker);
        // remaining 100 have distinct strictly increasing timestamps.
        List<Order> baselineOrders = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            Instant createdAt = (i < 50)
                    ? baseTs.plusSeconds(i / 5) // 5 tied orders per second
                    : baseTs.plusSeconds(100 + i);
            OrderId id = OrderId.deterministic(traderId, "po-base-" + i);
            long seq = 10_000L + i;
            Order order = Order.acceptNewLimit(
                    id, acmeInstId, traderId, "po-base-" + i,
                    "a".repeat(64), OrderSide.BUY, PriceTicks.of(10_000L), 10L, seq, createdAt);
            orderRepository.insert(order);
            baselineOrders.add(order);
        }

        // PostgreSQL compares UUIDs as unsigned 128-bit values (matching lowercase canonical hex order),
        // whereas Java's UUID.compareTo() compares signed 64-bit halves.
        List<OrderId> expectedBaselineOrder = baselineOrders.stream()
                .sorted(Comparator.comparing(Order::createdAt).reversed()
                        .thenComparing(o -> o.orderId().value().toString(), Comparator.reverseOrder()))
                .map(Order::orderId)
                .toList();
        Set<OrderId> baselineIds = new HashSet<>(expectedBaselineOrder);

        CountDownLatch startNewInserts = new CountDownLatch(1);
        CountDownLatch firstNewInserted = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Set<OrderId>> writerFuture = pool.submit(() -> {
            assertThat(startNewInserts.await(5, TimeUnit.SECONDS)).isTrue();
            Set<OrderId> inserted = new HashSet<>();
            for (int i = 0; i < 15; i++) {
                Instant newerTs = baseTs.plusSeconds(10_000 + i);
                OrderId id = OrderId.deterministic(traderId, "po-new-" + i);
                Order order = Order.acceptNewLimit(
                        id, acmeInstId, traderId, "po-new-" + i,
                        "b".repeat(64), OrderSide.BUY, PriceTicks.of(10_000L), 10L, 20_000L + i, newerTs);
                orderRepository.insert(order);
                inserted.add(id);
                if (i == 0) {
                    firstNewInserted.countDown();
                }
            }
            return inserted;
        });

        List<Order> collected = new ArrayList<>();
        Set<OrderId> seenIds = new HashSet<>();
        try {
            // Page 1 (limit=50) before concurrent inserts begin.
            var page1 = exchangeService.listOrders(traderId, null, null, null, 50);
            assertThat(page1.orders()).hasSize(50);
            assertThat(page1.nextCursor()).isNotNull();
            for (Order o : page1.orders()) {
                assertThat(seenIds.add(o.orderId())).isTrue();
                collected.add(o);
            }

            // Trigger concurrent inserts of newer orders while paginating pages 2 & 3.
            startNewInserts.countDown();
            assertThat(firstNewInserted.await(5, TimeUnit.SECONDS)).isTrue();

            String cursor = page1.nextCursor();
            while (cursor != null) {
                var page = exchangeService.listOrders(traderId, null, null, cursor, 50);
                for (Order o : page.orders()) {
                    assertThat(seenIds.add(o.orderId())).isTrue();
                    collected.add(o);
                }
                cursor = page.nextCursor();
            }

            Set<OrderId> newerIds = writerFuture.get(10, TimeUnit.SECONDS);
            assertThat(newerIds).hasSize(15);

            // Moving-dataset contract: all 150 baseline orders returned exactly once in exact tie-broken order;
            // newer orders inserted ahead of the cursor do NOT duplicate or displace older pages.
            assertThat(collected).hasSize(150);
            assertThat(seenIds).isEqualTo(baselineIds);
            assertThat(collected).extracting(Order::orderId).containsExactlyElementsOf(expectedBaselineOrder);

            // Verify strict descending (created_at DESC, order_id DESC) incl. tied timestamps.
            for (int i = 1; i < collected.size(); i++) {
                Order prev = collected.get(i - 1);
                Order curr = collected.get(i);
                int tsCmp = prev.createdAt().compareTo(curr.createdAt());
                boolean validOrder = tsCmp > 0
                        || (tsCmp == 0 && prev.orderId().value().toString().compareTo(curr.orderId().value().toString()) > 0);
                assertThat(validOrder).isTrue();
            }

            // Fresh page 1 sees all 15 newly inserted orders at the very top.
            var freshPage1 = exchangeService.listOrders(traderId, null, null, null, 50);
            assertThat(freshPage1.orders().stream().limit(15).map(Order::orderId).toList())
                    .containsExactlyInAnyOrderElementsOf(newerIds);
        } finally {
            startNewInserts.countDown();
            pool.shutdownNow();
        }

        // Malformed / tampered OrderCursor tokens rejected cleanly.
        assertThatThrownBy(() -> OrderCursor.decode(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode("   ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode("!!!invalid-base64!!!")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode(b64("missing-dot-and-colon"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode(b64("1700000000.1000000000:" + UUID.randomUUID())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode(b64("1700000000.-1:" + UUID.randomUUID())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderCursor.decode(b64("1700000000.123:not-a-uuid")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void persistsVersionedEventsInAscendingOrder() throws Exception {
        Symbol nova = Symbol.of("NOVA");
        SubmitOutcome maker = exchangeService.submitOrder("ev-maker", "ev-m1", nova,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 50L, "ev-c1");
        exchangeService.submitOrder("ev-taker", "ev-t1", nova,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 20L, "ev-c2");
        exchangeService.cancelOrder(maker.order().orderId(), "ev-maker", "ev-c3");

        List<EngineEvent> events = orderEventRepository.findByOrderId(maker.order().orderId());
        assertThat(events).hasSize(3);

        for (int i = 0; i < events.size(); i++) {
            EngineEvent ev = events.get(i);
            JsonNode json = objectMapper.readTree(ev.payloadJson());
            assertThat(json.isObject()).isTrue();
            assertThat(json.has("schemaVersion")).isTrue();
            assertThat(json.get("schemaVersion").isInt()).isTrue();
            assertThat(json.get("schemaVersion").asInt()).isEqualTo(1);
            if (i > 0) {
                EngineEvent prev = events.get(i - 1);
                boolean ascending = prev.engineSeq() < ev.engineSeq()
                        || (prev.engineSeq() == ev.engineSeq() && prev.eventIndex() < ev.eventIndex());
                assertThat(ascending).isTrue();
            }
        }
    }

    private static String b64(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
