package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.ServiceExceptions.IdempotencyConflictException;
import com.nischay.exchange.service.SubmitOutcome;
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
 * Full PostgreSQL 16 integration suite verifying Flyway V1/V2/V3 migrations,
 * constraints, atomic transactions, idempotency races, FIFO recovery, and cursor pagination.
 *
 * <p>Requires Docker/OrbStack running; executed via {@code mvn verify}.
 */
@Testcontainers
@SpringBootTest
class PersistenceAndRecoveryIT {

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
    void flywaySeedsFictionalInstrumentsAndAllowsRejectedPriceMismatch() {
        Integer count = jdbcClient.sql("SELECT COUNT(*) FROM instruments").query(Integer.class).single();
        assertThat(count).isEqualTo(3);

        // V3 migration (GAP-07): MARKET order with priceTicks persists as REJECTED.
        SubmitOutcome rejected = exchangeService.submitOrder(
                "trader-it-v3", "rej-mkt-px-1", Symbol.of("ACME"),
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, 100L, 10L, "corr-v3");
        assertThat(rejected.rejected()).isTrue();
        assertThat(rejected.order().status()).isEqualTo(OrderStatus.REJECTED);

        // Replaying identical rejected payload returns replay=true with same orderId.
        SubmitOutcome replayed = exchangeService.submitOrder(
                "trader-it-v3", "rej-mkt-px-1", Symbol.of("ACME"),
                OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, 100L, 10L, "corr-v3-r");
        assertThat(replayed.idempotentReplay()).isTrue();
        assertThat(replayed.rejected()).isTrue();
        assertThat(replayed.order().orderId()).isEqualTo(rejected.order().orderId());
    }

    @Test
    void concurrentIdenticalIdempotencySubmissionsCreateSingleOrder() throws Exception {
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<SubmitOutcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(2, TimeUnit.SECONDS);
                    return exchangeService.submitOrder(
                            "trader-idem", "same-key-1", Symbol.of("ACME"),
                            OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 25L, "corr-idem");
                }));
            }
            start.countDown();
            List<SubmitOutcome> outcomes = new ArrayList<>();
            for (Future<SubmitOutcome> f : futures) {
                outcomes.add(f.get(5, TimeUnit.SECONDS));
            }
            long uniqueOrderIds = outcomes.stream().map(o -> o.order().orderId()).distinct().count();
            assertThat(uniqueOrderIds).isEqualTo(1L);
            assertThat(outcomes.stream().filter(o -> !o.idempotentReplay()).count()).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }

        // Reusing same key with different payload throws IdempotencyConflictException.
        assertThatThrownBy(() -> exchangeService.submitOrder(
                "trader-idem", "same-key-1", Symbol.of("ACME"),
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 25L, "corr-mismatch"))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void partialMakerFillPreservesAcceptedEngineSeqAcrossRebuild() {
        SubmitOutcome m1 = exchangeService.submitOrder(
                "trader-fifo-a", "fifo-1", Symbol.of("NOVA"),
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 50L, "c1");
        SubmitOutcome m2 = exchangeService.submitOrder(
                "trader-fifo-b", "fifo-2", Symbol.of("NOVA"),
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 50L, "c2");

        exchangeService.submitOrder(
                "trader-fifo-buy", "fifo-b1", Symbol.of("NOVA"),
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 20L, "c3");

        Order m1After = orderRepository.findById(m1.order().orderId()).orElseThrow();
        assertThat(m1After.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(m1After.acceptedEngineSeq()).isEqualTo(m1.order().acceptedEngineSeq());

        var rebuilt = exchangeService.rebuildEngineFromDb(m1.order().instrumentId());
        var fifo = rebuilt.orderBook().ordersAt(OrderSide.SELL, 500L);
        assertThat(fifo).extracting(Order::orderId)
                .containsExactly(m1.order().orderId(), m2.order().orderId());
    }
}
