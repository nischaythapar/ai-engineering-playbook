package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.ServiceExceptions.OrderNotCancelableException;
import com.nischay.exchange.service.SubmitOutcome;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
 * Stress-tests cancel-vs-fill concurrency for 1,000 iterations with a {@link CyclicBarrier}
 * against live PostgreSQL 16 (ET-307 / AC-307-1).
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
class CancelRaceIT {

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
    JdbcClient jdbcClient;

    @Test
    void thousandIterationsCancelVsFillPreserveConservationAndValidTerminalStates() throws Exception {
        int iterations = 1_000;
        Symbol acme = Symbol.of("ACME");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicInteger fillWins = new AtomicInteger();
        AtomicInteger cancelWins = new AtomicInteger();

        try {
            for (int i = 0; i < iterations; i++) {
                long price = 10_000L + (i % 50);
                SubmitOutcome maker = exchangeService.submitOrder(
                        "race-maker", "rm-" + i, acme,
                        OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, price, 20L, "rm-c-" + i);
                var makerId = maker.order().orderId();

                CyclicBarrier barrier = new CyclicBarrier(2);
                int idx = i;

                Future<Boolean> cancelFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        exchangeService.cancelOrder(makerId, "race-maker", "rc-c-" + idx);
                        return true;
                    } catch (OrderNotCancelableException ex) {
                        return false;
                    }
                });

                Future<SubmitOutcome> fillFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return exchangeService.submitOrder(
                            "race-taker", "rt-" + idx, acme,
                            OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, price, 20L, "rt-c-" + idx);
                });

                boolean canceled = cancelFuture.get(10, TimeUnit.SECONDS);
                SubmitOutcome taker = fillFuture.get(10, TimeUnit.SECONDS);

                Order makerDb = orderRepository.findById(makerId).orElseThrow();
                assertThat(makerDb.filledQty()).isGreaterThanOrEqualTo(0L);
                assertThat(makerDb.remainingQty()).isEqualTo(0L);
                assertThat(makerDb.canceledQty()).isGreaterThanOrEqualTo(0L);
                assertThat(makerDb.filledQty() + makerDb.remainingQty() + makerDb.canceledQty())
                        .isEqualTo(makerDb.originalQty());

                if (canceled) {
                    cancelWins.incrementAndGet();
                    assertThat(makerDb.status()).isEqualTo(OrderStatus.CANCELED);
                    assertThat(makerDb.filledQty()).isEqualTo(0L);
                    assertThat(makerDb.canceledQty()).isEqualTo(20L);
                    assertThat(taker.order().status()).isEqualTo(OrderStatus.NEW);
                    // Clean up resting taker so next iteration starts with empty price level.
                    exchangeService.cancelOrder(taker.order().orderId(), "race-taker", "cleanup-" + idx);
                } else {
                    fillWins.incrementAndGet();
                    assertThat(makerDb.status()).isEqualTo(OrderStatus.FILLED);
                    assertThat(makerDb.filledQty()).isEqualTo(20L);
                    assertThat(makerDb.canceledQty()).isEqualTo(0L);
                    assertThat(taker.order().status()).isEqualTo(OrderStatus.FILLED);
                }

                long execSum = executionRepository.findByOrderId(makerId).stream()
                        .mapToLong(e -> e.quantity().value())
                        .sum();
                assertThat(execSum).isEqualTo(makerDb.filledQty());
            }
        } finally {
            pool.shutdownNow();
        }

        // Book must be completely clean after 1,000 paired iterations.
        var snap = exchangeService.getOrderBookSnapshot(acme, 50);
        assertThat(snap.bids()).isEmpty();
        assertThat(snap.asks()).isEmpty();

        // Confirm zero open orders remain in PostgreSQL.
        Long openCount = jdbcClient.sql(
                "SELECT COUNT(*) FROM orders WHERE status IN ('NEW', 'PARTIALLY_FILLED')")
                .query(Long.class).single();
        assertThat(openCount).isZero();
        assertThat(fillWins.get() + cancelWins.get()).isEqualTo(iterations);
    }

    @Test
    void partialFillVsCancelRacePreservesConservationSequenceAndSnapshot() throws Exception {
        int iterations = 500;
        Symbol acme = Symbol.of("ACME");
        long acmeInstId = jdbcClient.sql("SELECT instrument_id FROM instruments WHERE symbol = 'ACME'")
                .query(Long.class).single();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicInteger fillWins = new AtomicInteger();
        AtomicInteger cancelWins = new AtomicInteger();

        try {
            for (int i = 0; i < iterations; i++) {
                long price = 10_500L + (i % 50);
                // 1. Place resting maker qty 30.
                SubmitOutcome maker = exchangeService.submitOrder(
                        "prace-maker", "prm-" + i, acme,
                        OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, price, 30L, "prm-c-" + i);
                var makerId = maker.order().orderId();
                long makerAcceptedSeq = maker.order().acceptedEngineSeq();

                // 2. Partially fill maker by 10 -> PARTIALLY_FILLED (filled=10, remaining=20, canceled=0).
                SubmitOutcome primer = exchangeService.submitOrder(
                        "prace-primer", "prp-" + i, acme,
                        OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, price, 10L, "prp-c-" + i);
                assertThat(primer.order().status()).isEqualTo(OrderStatus.FILLED);

                long seqBeforeRace = jdbcClient.sql(
                        "SELECT last_engine_seq FROM instruments WHERE instrument_id = :id")
                        .param("id", acmeInstId).query(Long.class).single();

                // 3. Race cancel vs crossing order for the remaining 20 using CyclicBarrier.
                CyclicBarrier barrier = new CyclicBarrier(2);
                int idx = i;

                Future<Boolean> cancelFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        exchangeService.cancelOrder(makerId, "prace-maker", "prc-c-" + idx);
                        return true;
                    } catch (OrderNotCancelableException ex) {
                        return false;
                    }
                });

                Future<SubmitOutcome> fillFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return exchangeService.submitOrder(
                            "prace-taker", "prt-" + idx, acme,
                            OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, price, 20L, "prt-c-" + idx);
                });

                boolean canceled = cancelFuture.get(10, TimeUnit.SECONDS);
                SubmitOutcome taker = fillFuture.get(10, TimeUnit.SECONDS);

                // 4. Re-read BOTH maker and taker from PostgreSQL and assert conservation & immutability.
                Order makerDb = orderRepository.findById(makerId).orElseThrow();
                Order takerDb = orderRepository.findById(taker.order().orderId()).orElseThrow();

                assertThat(makerDb.acceptedEngineSeq()).isEqualTo(makerAcceptedSeq);
                assertThat(makerDb.filledQty()).isGreaterThanOrEqualTo(0L);
                assertThat(makerDb.remainingQty()).isEqualTo(0L);
                assertThat(makerDb.canceledQty()).isGreaterThanOrEqualTo(0L);
                assertThat(makerDb.filledQty() + makerDb.remainingQty() + makerDb.canceledQty())
                        .isEqualTo(makerDb.originalQty());
                assertThat(takerDb.filledQty() + takerDb.remainingQty() + takerDb.canceledQty())
                        .isEqualTo(takerDb.originalQty());

                var makerExecs = executionRepository.findByOrderId(makerId);
                long execSum = makerExecs.stream().mapToLong(e -> e.quantity().value()).sum();
                assertThat(execSum).isEqualTo(makerDb.filledQty());
                assertThat(makerExecs.stream().map(e -> e.tradeId()).distinct().count())
                        .isEqualTo(makerExecs.size());

                long seqAfterRace = jdbcClient.sql(
                        "SELECT last_engine_seq FROM instruments WHERE instrument_id = :id")
                        .param("id", acmeInstId).query(Long.class).single();

                if (canceled) {
                    cancelWins.incrementAndGet();
                    assertThat(makerDb.status()).isEqualTo(OrderStatus.CANCELED);
                    assertThat(makerDb.filledQty()).isEqualTo(10L);
                    assertThat(makerDb.canceledQty()).isEqualTo(20L);
                    assertThat(makerExecs).hasSize(1);
                    assertThat(takerDb.status()).isEqualTo(OrderStatus.NEW);
                    assertThat(takerDb.filledQty()).isEqualTo(0L);
                    assertThat(takerDb.remainingQty()).isEqualTo(20L);
                    assertThat(seqAfterRace).isEqualTo(seqBeforeRace + 2L);
                    // Clean up resting taker so next iteration starts clean.
                    exchangeService.cancelOrder(takerDb.orderId(), "prace-taker", "pcleanup-" + idx);
                } else {
                    fillWins.incrementAndGet();
                    assertThat(makerDb.status()).isEqualTo(OrderStatus.FILLED);
                    assertThat(makerDb.filledQty()).isEqualTo(30L);
                    assertThat(makerDb.canceledQty()).isEqualTo(0L);
                    assertThat(makerExecs).hasSize(2);
                    assertThat(takerDb.status()).isEqualTo(OrderStatus.FILLED);
                    assertThat(takerDb.filledQty()).isEqualTo(20L);
                    assertThat(takerDb.remainingQty()).isEqualTo(0L);
                    // Losing cancel throws OrderNotCancelableException and consumes zero engineSeq.
                    assertThat(seqAfterRace).isEqualTo(seqBeforeRace + 1L);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        Long dbLastSeq = jdbcClient.sql(
                "SELECT last_engine_seq FROM instruments WHERE instrument_id = :id")
                .param("id", acmeInstId).query(Long.class).single();
        var snap = exchangeService.getOrderBookSnapshot(acme, 50);
        assertThat(snap.asOfEngineSeq()).isEqualTo(dbLastSeq);
        assertThat(snap.bids()).isEmpty();
        assertThat(snap.asks()).isEmpty();

        Long openCount = jdbcClient.sql(
                "SELECT COUNT(*) FROM orders WHERE status IN ('NEW', 'PARTIALLY_FILLED')")
                .query(Long.class).single();
        assertThat(openCount).isZero();
        assertThat(fillWins.get() + cancelWins.get()).isEqualTo(iterations);
    }
}
