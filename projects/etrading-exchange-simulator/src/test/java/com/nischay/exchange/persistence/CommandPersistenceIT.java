package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Quantity;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.SubmitOutcome;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test for ET-303 ({@code AC-303-1}): proves atomic consistency between
 * PostgreSQL ACID transactions and the in-memory {@code StagedDelta} when a failure
 * occurs mid-transaction during execution insertion.
 */
@Testcontainers
@SpringBootTest
class CommandPersistenceIT {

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
    OrderRepository orderRepository;

    @Autowired
    JdbcClient jdbcClient;

    @SpyBean
    ExecutionRepository executionRepository;

    @Test
    void rollbackLeavesZeroGhosts() {
        Symbol symbol = Symbol.of("ACME");

        // Two resting SELL makers at the same price level so the crossing BUY both pops the
        // FIFO head (maker1, qty 30) and partially fills the second resting order (maker2, qty 20).
        SubmitOutcome maker1 = exchangeService.submitOrder(
                "trader-tx-m1", "tx-m1", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 30L, "corr-m1");
        SubmitOutcome maker2 = exchangeService.submitOrder(
                "trader-tx-m2", "tx-m2", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 20L, "corr-m2");

        long instrumentId = maker1.order().instrumentId();
        OrderBookSnapshot baselineSnapshot = exchangeService.getOrderBookSnapshot(symbol, 10);
        long baselineEngineSeq = instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq();
        int baselineOrderCount = countTable("orders");
        int baselineExecutionCount = countTable("executions");
        int baselineEventCount = countTable("order_events");

        assertThat(baselineSnapshot.asks()).hasSize(1);
        assertThat(baselineSnapshot.asks().get(0).priceTicks()).isEqualTo(PriceTicks.of(10_000L));
        assertThat(baselineSnapshot.asks().get(0).totalQty()).isEqualTo(Quantity.of(50L));
        assertThat(baselineSnapshot.asks().get(0).orderCount()).isEqualTo(2);

        AtomicBoolean failOnce = new AtomicBoolean(true);
        AtomicBoolean faultFired = new AtomicBoolean(false);
        AtomicBoolean txActiveDuringFault = new AtomicBoolean(false);
        AtomicInteger uncommittedTakerCount = new AtomicInteger(-1);
        AtomicReference<String> uncommittedMaker1Status = new AtomicReference<>();
        AtomicReference<String> uncommittedMaker2Status = new AtomicReference<>();
        AtomicReference<OrderId> failedTakerOrderId = new AtomicReference<>();

        doAnswer(invocation -> {
            if (!failOnce.compareAndSet(true, false)) {
                return invocation.callRealMethod();
            }
            @SuppressWarnings("unchecked")
            List<Execution> executions = invocation.getArgument(0);
            OrderId takerId = executions.get(0).takerOrderId();
            failedTakerOrderId.set(takerId);
            faultFired.set(true);

            // Prove @Transactional opened a real PostgreSQL transaction and prior SQL writes
            // (taker insert + maker updates) actually executed on this connection before failing.
            txActiveDuringFault.set(TransactionSynchronizationManager.isActualTransactionActive());
            uncommittedTakerCount.set(jdbcClient.sql("SELECT COUNT(*) FROM orders WHERE order_id = :id")
                    .param("id", takerId.value())
                    .query(Integer.class)
                    .single());
            uncommittedMaker1Status.set(jdbcClient.sql("SELECT status FROM orders WHERE order_id = :id")
                    .param("id", maker1.order().orderId().value())
                    .query(String.class)
                    .single());
            uncommittedMaker2Status.set(jdbcClient.sql("SELECT status FROM orders WHERE order_id = :id")
                    .param("id", maker2.order().orderId().value())
                    .query(String.class)
                    .single());

            // Non-ambiguous runtime exception triggers PG ROLLBACK and StagedDelta.rollback().
            throw new IllegalStateException("Injected mid-tx failure during execution insert");
        }).when(executionRepository).insertAll(anyList());

        assertThatThrownBy(() -> exchangeService.submitOrder(
                "trader-tx-taker", "tx-taker-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 40L, "corr-taker-fail"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Injected mid-tx failure during execution insert");

        // 1. Verify the fault actually fired mid-transaction after real DB writes occurred.
        assertThat(faultFired.get()).isTrue();
        assertThat(txActiveDuringFault.get()).isTrue();
        assertThat(uncommittedTakerCount.get()).isEqualTo(1);
        assertThat(uncommittedMaker1Status.get()).isEqualTo(OrderStatus.FILLED.name());
        assertThat(uncommittedMaker2Status.get()).isEqualTo(OrderStatus.PARTIALLY_FILLED.name());

        // 2. Verify PostgreSQL rolled back every write — zero partial DB state remains.
        assertThat(orderRepository.findById(failedTakerOrderId.get())).isEmpty();
        assertThat(countTable("orders")).isEqualTo(baselineOrderCount);
        assertThat(countTable("executions")).isEqualTo(baselineExecutionCount);
        assertThat(countTable("order_events")).isEqualTo(baselineEventCount);
        assertThat(instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq())
                .isEqualTo(baselineEngineSeq);

        Order maker1AfterRollback = orderRepository.findById(maker1.order().orderId()).orElseThrow();
        assertThat(maker1AfterRollback.status()).isEqualTo(OrderStatus.NEW);
        assertThat(maker1AfterRollback.filledQty()).isEqualTo(0L);
        assertThat(maker1AfterRollback.remainingQty()).isEqualTo(30L);
        assertThat(maker1AfterRollback.acceptedEngineSeq()).isEqualTo(maker1.order().acceptedEngineSeq());

        Order maker2AfterRollback = orderRepository.findById(maker2.order().orderId()).orElseThrow();
        assertThat(maker2AfterRollback.status()).isEqualTo(OrderStatus.NEW);
        assertThat(maker2AfterRollback.filledQty()).isEqualTo(0L);
        assertThat(maker2AfterRollback.remainingQty()).isEqualTo(20L);
        assertThat(maker2AfterRollback.acceptedEngineSeq()).isEqualTo(maker2.order().acceptedEngineSeq());

        // 3. Verify published snapshot is completely unchanged (no memory ghosts published).
        OrderBookSnapshot snapshotAfterRollback = exchangeService.getOrderBookSnapshot(symbol, 10);
        assertThat(snapshotAfterRollback.asOfEngineSeq()).isEqualTo(baselineSnapshot.asOfEngineSeq());
        assertThat(snapshotAfterRollback.bestAskTicks()).isEqualTo(baselineSnapshot.bestAskTicks());
        assertThat(snapshotAfterRollback.bids()).isEqualTo(baselineSnapshot.bids());
        assertThat(snapshotAfterRollback.asks()).isEqualTo(baselineSnapshot.asks());

        // 4. Retry the exact same logical order without triggering recovery.
        // Proves live in-memory StagedDelta.rollback() restored popped maker1 at FIFO head (0),
        // restored maker2 to qty 20, and reverted engine.lastEngineSeq() to baselineEngineSeq.
        SubmitOutcome retry = exchangeService.submitOrder(
                "trader-tx-taker", "tx-taker-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 40L, "corr-taker-retry");

        assertThat(retry.idempotentReplay()).isFalse();
        assertThat(retry.rejected()).isFalse();
        assertThat(retry.order().status()).isEqualTo(OrderStatus.FILLED);
        assertThat(retry.order().filledQty()).isEqualTo(40L);
        assertThat(retry.order().remainingQty()).isEqualTo(0L);
        assertThat(retry.order().acceptedEngineSeq()).isEqualTo(baselineEngineSeq + 1);
        assertThat(retry.fills()).hasSize(2);
        assertThat(retry.fills().get(0).makerOrderId()).isEqualTo(maker1.order().orderId());
        assertThat(retry.fills().get(0).quantity()).isEqualTo(Quantity.of(30L));
        assertThat(retry.fills().get(0).fillIndex()).isEqualTo(0);
        assertThat(retry.fills().get(1).makerOrderId()).isEqualTo(maker2.order().orderId());
        assertThat(retry.fills().get(1).quantity()).isEqualTo(Quantity.of(10L));
        assertThat(retry.fills().get(1).fillIndex()).isEqualTo(1);

        // Verify final persisted and snapshot state after retry.
        assertThat(countTable("orders")).isEqualTo(baselineOrderCount + 1);
        assertThat(countTable("executions")).isEqualTo(baselineExecutionCount + 2);
        assertThat(instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq())
                .isEqualTo(baselineEngineSeq + 1);

        Order maker1Final = orderRepository.findById(maker1.order().orderId()).orElseThrow();
        assertThat(maker1Final.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(maker1Final.remainingQty()).isEqualTo(0L);
        assertThat(maker1Final.acceptedEngineSeq()).isEqualTo(maker1.order().acceptedEngineSeq());

        Order maker2Final = orderRepository.findById(maker2.order().orderId()).orElseThrow();
        assertThat(maker2Final.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(maker2Final.filledQty()).isEqualTo(10L);
        assertThat(maker2Final.remainingQty()).isEqualTo(10L);
        assertThat(maker2Final.acceptedEngineSeq()).isEqualTo(maker2.order().acceptedEngineSeq());

        OrderBookSnapshot snapshotAfterRetry = exchangeService.getOrderBookSnapshot(symbol, 10);
        assertThat(snapshotAfterRetry.asOfEngineSeq()).isEqualTo(baselineEngineSeq + 1);
        assertThat(snapshotAfterRetry.asks()).hasSize(1);
        assertThat(snapshotAfterRetry.asks().get(0).priceTicks()).isEqualTo(PriceTicks.of(10_000L));
        assertThat(snapshotAfterRetry.asks().get(0).totalQty()).isEqualTo(Quantity.of(10L));
        assertThat(snapshotAfterRetry.asks().get(0).orderCount()).isEqualTo(1);
        assertThat(snapshotAfterRetry.bids()).isEmpty();

        // 5. Repeat identical submission to confirm idempotency (zero duplicate orders/executions).
        SubmitOutcome replay = exchangeService.submitOrder(
                "trader-tx-taker", "tx-taker-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 40L, "corr-taker-replay");
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.order().orderId()).isEqualTo(retry.order().orderId());
        assertThat(replay.fills()).hasSize(2);
        assertThat(countTable("orders")).isEqualTo(baselineOrderCount + 1);
        assertThat(countTable("executions")).isEqualTo(baselineExecutionCount + 2);
    }

    private int countTable(String tableName) {
        return jdbcClient.sql("SELECT COUNT(*) FROM " + tableName).query(Integer.class).single();
    }
}
