package com.nischay.exchange.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.nischay.exchange.engine.CommandResult;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.SubmitOutcome;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for ET-306 ({@code AC-306-1} and {@code AC-306-2}):
 * <ul>
 *   <li>{@link #rebuildsFifoOrderBeforeReady()} — proves Spring readiness refuses traffic
 *       ({@code REFUSING_TRAFFIC} / HTTP 503 {@code OUT_OF_SERVICE}) and recovering partition
 *       rejects commands until DB rebuild completes, preserving FIFO order for partially filled makers.</li>
 *   <li>{@link #ambiguousCommitTriggersReload()} — proves recovery when PostgreSQL genuinely
 *       commits a transaction before the application loses commit confirmation, and that retry
 *       returns the original committed outcome via idempotency with zero duplicates.</li>
 * </ul>
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
@AutoConfigureMockMvc
class StartupRecoveryIT {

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

    /**
     * Test-only hook wrapping OUTSIDE Spring's {@code @Transactional} proxy on
     * {@link CommandPersistenceService} so faults execute strictly AFTER PostgreSQL COMMIT.
     */
    @TestConfiguration
    static class PostCommitFaultConfig {

        static final AtomicReference<Consumer<CommandResult>> AFTER_COMMIT_HOOK = new AtomicReference<>();

        @Bean
        @org.springframework.core.annotation.Order(Ordered.LOWEST_PRECEDENCE)
        BeanPostProcessor postCommitFaultInjector() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (!(bean instanceof CommandPersistenceService)) {
                        return bean;
                    }
                    ProxyFactory factory = new ProxyFactory(bean);
                    factory.setProxyTargetClass(true);
                    factory.addAdvice((MethodInterceptor) invocation -> {
                        Object ret = invocation.proceed(); // Runs inside @Transactional proxy -> real PG COMMIT completes here
                        if ("commitSubmit".equals(invocation.getMethod().getName())) {
                            Consumer<CommandResult> hook = AFTER_COMMIT_HOOK.getAndSet(null);
                            if (hook != null) {
                                hook.accept((CommandResult) invocation.getArguments()[1]);
                            }
                        }
                        return ret;
                    });
                    return factory.getProxy();
                }
            };
        }
    }

    @Autowired
    ExchangeService exchangeService;

    @Autowired
    InstrumentRepository instrumentRepository;

    @Autowired
    ExecutionRepository executionRepository;

    @Autowired
    ApplicationAvailability applicationAvailability;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    MockMvc mockMvc;

    @SpyBean
    OrderRepository orderRepository;

    @AfterEach
    void cleanupHooks() {
        PostCommitFaultConfig.AFTER_COMMIT_HOOK.set(null);
        reset(orderRepository);
    }

    @Test
    void rebuildsFifoOrderBeforeReady() throws Exception {
        Symbol symbol = Symbol.of("ACME");

        // Populate book with two resting SELL makers at 10_000 ticks, then partially fill maker1.
        SubmitOutcome maker1 = exchangeService.submitOrder(
                "rec-m1", "rec-m1-1", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 50L, "corr-rec-m1");
        SubmitOutcome maker2 = exchangeService.submitOrder(
                "rec-m2", "rec-m2-1", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 50L, "corr-rec-m2");
        exchangeService.submitOrder(
                "rec-t1", "rec-t1-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 20L, "corr-rec-t1");

        long acmeInstrumentId = maker1.order().instrumentId();
        OrderBookSnapshot preRestartSnapshot = exchangeService.getOrderBookSnapshot(symbol, 10);
        assertThat(preRestartSnapshot.asks()).hasSize(1);
        assertThat(preRestartSnapshot.asks().get(0).totalQty()).isEqualTo(Quantity.of(80L));
        assertThat(preRestartSnapshot.asks().get(0).orderCount()).isEqualTo(2);

        // Baseline: Spring readiness is UP before restart recovery.
        assertThat(applicationAvailability.getReadinessState()).isEqualTo(ReadinessState.ACCEPTING_TRAFFIC);
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // Hold DB rebuild deterministically mid-flight during ExchangeService restart.
        CountDownLatch recoveryEntered = new CountDownLatch(1);
        CountDownLatch recoveryGate = new CountDownLatch(1);
        AtomicBoolean holdOnce = new AtomicBoolean(true);

        doAnswer(invocation -> {
            long instId = invocation.getArgument(0);
            if (instId == acmeInstrumentId && holdOnce.compareAndSet(true, false)) {
                recoveryEntered.countDown();
                if (!recoveryGate.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting to release recoveryGate");
                }
            }
            return invocation.callRealMethod();
        }).when(orderRepository).findOpenOrdersByInstrument(anyLong());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<?> restartFuture = null;
        try {
            restartFuture = pool.submit(() -> {
                exchangeService.stop();
                exchangeService.start();
            });

            // Wait until ExchangeService.start() is actively blocked rebuilding ACME from PostgreSQL.
            assertThat(recoveryEntered.await(5, TimeUnit.SECONDS)).isTrue();

            // Readiness must be REFUSING_TRAFFIC and /actuator/health/readiness must return 503.
            assertThat(applicationAvailability.getReadinessState()).isEqualTo(ReadinessState.REFUSING_TRAFFIC);
            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"));

            // Partition must refuse commands while recovering.
            assertThatThrownBy(() -> exchangeService.submitOrder(
                    "rec-blocked", "rec-blocked-1", symbol,
                    OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 10L, "corr-rec-blk"))
                    .isInstanceOf(PartitionRecoveringException.class);

            // Release rebuild and wait for restart recovery to finish.
            recoveryGate.countDown();
            restartFuture.get(5, TimeUnit.SECONDS);
        } finally {
            recoveryGate.countDown();
            pool.shutdownNow();
        }

        // Readiness returns to ACCEPTING_TRAFFIC (HTTP 200 UP) after recovery completes.
        assertThat(applicationAvailability.getReadinessState()).isEqualTo(ReadinessState.ACCEPTING_TRAFFIC);
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // Rebuilt snapshot matches pre-restart snapshot exactly.
        OrderBookSnapshot postRestartSnapshot = exchangeService.getOrderBookSnapshot(symbol, 10);
        assertThat(postRestartSnapshot.asOfEngineSeq()).isEqualTo(preRestartSnapshot.asOfEngineSeq());
        assertThat(postRestartSnapshot.bestAskTicks()).isEqualTo(preRestartSnapshot.bestAskTicks());
        assertThat(postRestartSnapshot.bids()).isEqualTo(preRestartSnapshot.bids());
        assertThat(postRestartSnapshot.asks()).isEqualTo(preRestartSnapshot.asks());

        // A crossing BUY for 30 MUST fill the partially filled maker1 FIRST (FIFO preserved).
        SubmitOutcome verifyFifo = exchangeService.submitOrder(
                "rec-verify", "rec-verify-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_000L, 30L, "corr-rec-v");
        assertThat(verifyFifo.fills()).hasSize(1);
        assertThat(verifyFifo.fills().get(0).makerOrderId()).isEqualTo(maker1.order().orderId());
        assertThat(verifyFifo.fills().get(0).quantity()).isEqualTo(Quantity.of(30L));

        Order maker1Final = orderRepository.findById(maker1.order().orderId()).orElseThrow();
        assertThat(maker1Final.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(maker1Final.acceptedEngineSeq()).isEqualTo(maker1.order().acceptedEngineSeq());
        assertThat(orderRepository.findById(maker2.order().orderId()).orElseThrow().status())
                .isEqualTo(OrderStatus.NEW);
    }

    @Test
    void ambiguousCommitTriggersReload() {
        Symbol symbol = Symbol.of("NOVA");

        // Two resting SELL makers at 500 ticks so crossing BUY qty 40 fills maker1 (30) + partial maker2 (10).
        SubmitOutcome maker1 = exchangeService.submitOrder(
                "amb-m1", "amb-m1-1", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 30L, "corr-amb-m1");
        SubmitOutcome maker2 = exchangeService.submitOrder(
                "amb-m2", "amb-m2-1", symbol,
                OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 500L, 20L, "corr-amb-m2");

        long instrumentId = maker1.order().instrumentId();
        long baselineEngineSeq = instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq();
        int baselineOrderCount = countTable("orders");
        int baselineExecutionCount = countTable("executions");
        int baselineEventCount = countTable("order_events");

        AtomicBoolean faultFired = new AtomicBoolean(false);
        AtomicBoolean txInactiveAfterCommit = new AtomicBoolean(false);
        AtomicInteger committedTakerCountBeforeThrow = new AtomicInteger(-1);
        AtomicInteger committedExecCountBeforeThrow = new AtomicInteger(-1);
        AtomicReference<OrderId> committedTakerId = new AtomicReference<>();
        AtomicReference<List<Execution>> committedExecutions = new AtomicReference<>();

        PostCommitFaultConfig.AFTER_COMMIT_HOOK.set(cmd -> {
            OrderId takerId = cmd.order().orderId();
            committedTakerId.set(takerId);
            faultFired.set(true);

            // Executed strictly AFTER Spring's @Transactional proxy returned & committed PostgreSQL.
            txInactiveAfterCommit.set(!TransactionSynchronizationManager.isActualTransactionActive());
            committedTakerCountBeforeThrow.set(
                    jdbcClient.sql("SELECT COUNT(*) FROM orders WHERE order_id = :id")
                            .param("id", takerId.value())
                            .query(Integer.class)
                            .single());
            committedExecCountBeforeThrow.set(
                    jdbcClient.sql("SELECT COUNT(*) FROM executions WHERE taker_order_id = :id")
                            .param("id", takerId.value())
                            .query(Integer.class)
                            .single());
            committedExecutions.set(executionRepository.findByOrderId(takerId));

            // Simulate lost commit confirmation: ambiguous exception triggers partition reload.
            throw new QueryTimeoutException("Simulated lost commit confirmation after PG COMMIT");
        });

        // 1. Command fails with ambiguous QueryTimeoutException AFTER PostgreSQL committed.
        assertThatThrownBy(() -> exchangeService.submitOrder(
                "amb-taker", "amb-taker-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 40L, "corr-amb-fail"))
                .isInstanceOf(QueryTimeoutException.class)
                .hasMessageContaining("Simulated lost commit confirmation after PG COMMIT");

        // 2. Prove PostgreSQL genuinely committed BEFORE the exception was thrown.
        assertThat(faultFired.get()).isTrue();
        assertThat(txInactiveAfterCommit.get()).isTrue();
        assertThat(committedTakerCountBeforeThrow.get()).isEqualTo(1);
        assertThat(committedExecCountBeforeThrow.get()).isEqualTo(2);
        assertThat(committedExecutions.get()).hasSize(2);

        // 3. Verify committed state persisted intact in PostgreSQL.
        assertThat(countTable("orders")).isEqualTo(baselineOrderCount + 1);
        assertThat(countTable("executions")).isEqualTo(baselineExecutionCount + 2);
        assertThat(instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq())
                .isEqualTo(baselineEngineSeq + 1);

        Order persistedTaker = orderRepository.findById(committedTakerId.get()).orElseThrow();
        assertThat(persistedTaker.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(persistedTaker.filledQty()).isEqualTo(40L);
        assertThat(persistedTaker.acceptedEngineSeq()).isEqualTo(baselineEngineSeq + 1);

        // 4. Verify partition reloaded the correct order-book state from PostgreSQL.
        OrderBookSnapshot recoveredSnapshot = exchangeService.getOrderBookSnapshot(symbol, 10);
        assertThat(recoveredSnapshot.asOfEngineSeq()).isEqualTo(baselineEngineSeq + 1);
        assertThat(recoveredSnapshot.asks()).hasSize(1);
        assertThat(recoveredSnapshot.asks().get(0).priceTicks()).isEqualTo(PriceTicks.of(500L));
        assertThat(recoveredSnapshot.asks().get(0).totalQty()).isEqualTo(Quantity.of(10L));
        assertThat(recoveredSnapshot.asks().get(0).orderCount()).isEqualTo(1);
        assertThat(recoveredSnapshot.bids()).isEmpty();

        int eventsAfterCommit = countTable("order_events");
        assertThat(eventsAfterCommit).isGreaterThan(baselineEventCount);

        // 5. Retry exact same logical command: returns original committed order & fills via idempotency.
        SubmitOutcome retry = exchangeService.submitOrder(
                "amb-taker", "amb-taker-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 40L, "corr-amb-retry");

        assertThat(retry.idempotentReplay()).isTrue();
        assertThat(retry.rejected()).isFalse();
        assertThat(retry.order().orderId()).isEqualTo(committedTakerId.get());
        assertThat(retry.order().status()).isEqualTo(OrderStatus.FILLED);
        assertThat(retry.order().acceptedEngineSeq()).isEqualTo(baselineEngineSeq + 1);
        assertThat(retry.fills()).hasSize(2);
        assertThat(retry.fills()).extracting(Execution::tradeId)
                .containsExactlyElementsOf(committedExecutions.get().stream().map(Execution::tradeId).toList());
        assertThat(retry.fills()).extracting(Execution::makerOrderId)
                .containsExactly(maker1.order().orderId(), maker2.order().orderId());
        assertThat(retry.fills()).extracting(e -> e.quantity().value())
                .containsExactly(30L, 10L);

        // Zero duplicate orders, executions, or events after retry.
        assertThat(countTable("orders")).isEqualTo(baselineOrderCount + 1);
        assertThat(countTable("executions")).isEqualTo(baselineExecutionCount + 2);
        assertThat(countTable("order_events")).isEqualTo(eventsAfterCommit);

        // 6. Verify partition is available again and advances engineSeq cleanly from recovered watermark.
        SubmitOutcome followUp = exchangeService.submitOrder(
                "amb-follow", "amb-follow-1", symbol,
                OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 500L, 10L, "corr-amb-follow");
        assertThat(followUp.idempotentReplay()).isFalse();
        assertThat(followUp.order().status()).isEqualTo(OrderStatus.FILLED);
        assertThat(followUp.order().acceptedEngineSeq()).isEqualTo(baselineEngineSeq + 2);
        assertThat(followUp.fills()).hasSize(1);
        assertThat(followUp.fills().get(0).makerOrderId()).isEqualTo(maker2.order().orderId());
        assertThat(followUp.fills().get(0).quantity()).isEqualTo(Quantity.of(10L));
        assertThat(instrumentRepository.findById(instrumentId).orElseThrow().lastEngineSeq())
                .isEqualTo(baselineEngineSeq + 2);
        assertThat(exchangeService.getOrderBookSnapshot(symbol, 10).asks()).isEmpty();
    }

    private int countTable(String tableName) {
        return jdbcClient.sql("SELECT COUNT(*) FROM " + tableName).query(Integer.class).single();
    }
}
