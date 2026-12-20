package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.engine.MatchingEngine;
import com.nischay.exchange.engine.OrderBook;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.InstrumentPartition;
import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.ServiceExceptions.QueueFullException;
import com.nischay.exchange.service.SubmitOutcome;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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
 * Verifies multi-instrument concurrency, bounded queue isolation, and ambiguous-commit recovery
 * (ET-305 / AC-305-1..2, ET-306 / AC-306-1..2).
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
class PartitionAndRecoveryIT {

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
    JdbcClient jdbcClient;

    @Test
    void sixteenThreadsAcrossTwoInstrumentsPreserveMonotonicSeqAndNoCrossedBook() throws Exception {
        int threads = 16;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<SubmitOutcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                Symbol sym = (idx % 2 == 0) ? Symbol.of("ACME") : Symbol.of("NOVA");
                OrderSide side = (idx % 4 < 2) ? OrderSide.BUY : OrderSide.SELL;
                long px = sym.value().equals("ACME") ? (side == OrderSide.BUY ? 10_010L : 10_000L)
                        : (side == OrderSide.BUY ? 510L : 500L);
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return exchangeService.submitOrder(
                            "mp-" + idx, "mp-ord-" + idx, sym,
                            side, OrderType.LIMIT, TimeInForce.GTC, px, 25L, "mp-c-" + idx);
                }));
            }
            start.countDown();
            for (Future<SubmitOutcome> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        for (String s : List.of("ACME", "NOVA")) {
            var snap = exchangeService.getOrderBookSnapshot(Symbol.of(s), 50);
            if (snap.bestBidTicks() != null && snap.bestAskTicks() != null) {
                assertThat(snap.bestBidTicks()).isLessThan(snap.bestAskTicks());
            }
            long instId = jdbcClient.sql("SELECT instrument_id FROM instruments WHERE symbol = :s")
                    .param("s", s).query(Long.class).single();
            List<Order> dbOpen = orderRepository.findOpenOrdersByInstrument(instId);
            long dbOpenQty = dbOpen.stream().mapToLong(Order::remainingQty).sum();
            long snapQty = snap.bids().stream().mapToLong(l -> l.totalQty().value()).sum()
                    + snap.asks().stream().mapToLong(l -> l.totalQty().value()).sum();
            assertThat(snapQty).isEqualTo(dbOpenQty);

            // Confirm unique last_engine_seq per execution sequence inside instrument.
            Long dupSeq = jdbcClient.sql("""
                    SELECT COUNT(*) FROM (
                        SELECT engine_seq, fill_index FROM executions
                        WHERE instrument_id = :id
                        GROUP BY engine_seq, fill_index HAVING COUNT(*) > 1
                    ) d
                    """).param("id", instId).query(Long.class).single();
            assertThat(dupSeq).isZero();
        }
    }

    @Test
    void queueSaturationAndAmbiguousRecoveryIsolatePartitions() throws Exception {
        Instrument acme = new Instrument(1L, Symbol.of("ACME"), "ACME", 2, 1L, 1L, 1L, 100_000L, 1L, 1_000L, InstrumentStatus.ACTIVE);
        Instrument nova = new Instrument(2L, Symbol.of("NOVA"), "NOVA", 2, 5L, 1L, 5L, 100_000L, 1L, 1_000L, InstrumentStatus.ACTIVE);
        CountDownLatch blocker = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch recoveryEntered = new CountDownLatch(1);
        CountDownLatch recoveryGate = new CountDownLatch(1);

        InstrumentPartition acmePart = new InstrumentPartition(
                "ACME", new MatchingEngine(acme, new OrderBook(acme), Clock.systemUTC(), 0L),
                1, 10, 2_000L,
                () -> {
                    recoveryEntered.countDown();
                    try {
                        recoveryGate.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    return new MatchingEngine(acme, new OrderBook(acme), Clock.systemUTC(), 0L);
                });
        InstrumentPartition novaPart = new InstrumentPartition(
                "NOVA", new MatchingEngine(nova, new OrderBook(nova), Clock.systemUTC(), 0L),
                4, 10, 2_000L,
                () -> new MatchingEngine(nova, new OrderBook(nova), Clock.systemUTC(), 0L));
        acmePart.start();
        novaPart.start();
        ExecutorService recoveryPool = Executors.newSingleThreadExecutor();
        try {
            // Occupy ACME writer thread + fill capacity-1 queue -> 3rd submit fails fast with QueueFullException.
            var running = acmePart.submit(eng -> {
                entered.countDown();
                try {
                    blocker.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return "ok";
            });
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var queued = acmePart.submit(eng -> "q");
            assertThatThrownBy(() -> acmePart.submit(eng -> "overflow"))
                    .isInstanceOf(QueueFullException.class);

            // NOVA remains completely unaffected.
            assertThat(novaPart.submit(eng -> "nova-ok").get(5, TimeUnit.SECONDS)).isEqualTo("nova-ok");

            // Drain ACME queue, then hold recovery mid-flight to verify RECOVERING (503) deterministically.
            blocker.countDown();
            running.get(5, TimeUnit.SECONDS);
            queued.get(5, TimeUnit.SECONDS);

            Future<Boolean> recoveryFuture = recoveryPool.submit(acmePart::triggerRecovery);
            assertThat(recoveryEntered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> acmePart.submit(eng -> "while-recovering"))
                    .isInstanceOf(PartitionRecoveringException.class);

            recoveryGate.countDown();
            assertThat(recoveryFuture.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(acmePart.submit(eng -> "recovered").get(5, TimeUnit.SECONDS))
                    .isEqualTo("recovered");
        } finally {
            blocker.countDown();
            recoveryGate.countDown();
            recoveryPool.shutdownNow();
            acmePart.stop();
            novaPart.stop();
        }
    }
}
