package com.nischay.exchange.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.engine.CommandResult;
import com.nischay.exchange.engine.MatchingEngine;
import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.ServiceExceptions.QueueFullException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class InstrumentPartitionTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
    private static final String HASH = "f".repeat(64);
    private static final Instrument ACME = new Instrument(
            1L, Symbol.of("ACME"), "Acme", 2, 1L, 1L, 100L, 10_000L, 1L, 1_000L, InstrumentStatus.ACTIVE);
    private static final Instrument NOVA = new Instrument(
            2L, Symbol.of("NOVA"), "Nova", 2, 5L, 1L, 500L, 10_000L, 1L, 1_000L, InstrumentStatus.ACTIVE);

    @Test
    void enforcesBoundedQueueAndIsolatesOtherInstruments() throws Exception {
        CountDownLatch blocker = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(1);
        InstrumentPartition acme = new InstrumentPartition(
                "ACME", new MatchingEngine(ACME, FIXED_CLOCK), 1, 50, 1000L,
                () -> new MatchingEngine(ACME, FIXED_CLOCK));
        InstrumentPartition nova = new InstrumentPartition(
                "NOVA", new MatchingEngine(NOVA, FIXED_CLOCK), 4, 50, 1000L,
                () -> new MatchingEngine(NOVA, FIXED_CLOCK));
        acme.start();
        nova.start();
        try {
            // Occupy writer thread + fill the single queue slot.
            acme.submit(e -> {
                entered.countDown();
                try {
                    blocker.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return "held";
            });
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            acme.submit(e -> "queued");

            assertThatThrownBy(() -> acme.submit(e -> "overflow"))
                    .isInstanceOf(QueueFullException.class);

            // NOVA remains completely unaffected.
            CommandResult novaRes = nova.submit(e -> e.submitLimit(
                    "trader-a", "n1", HASH, OrderSide.BUY, TimeInForce.GTC, 500L, 10L, "c1"))
                    .get(2, TimeUnit.SECONDS);
            assertThat(novaRes.engineSeq()).isEqualTo(1L);
        } finally {
            blocker.countDown();
            acme.stop();
            nova.stop();
        }
    }

    @Test
    void recoveryRebuildsEngineAndRejectsDuringRecovering() {
        AtomicInteger loads = new AtomicInteger();
        InstrumentPartition acme = new InstrumentPartition(
                "ACME", new MatchingEngine(ACME, FIXED_CLOCK), 4, 50, 1000L,
                () -> {
                    loads.incrementAndGet();
                    return new MatchingEngine(ACME, new com.nischay.exchange.engine.OrderBook(ACME), FIXED_CLOCK, 42L);
                });
        // Before start(), state is STARTING -> rejects with PartitionRecoveringException.
        assertThatThrownBy(() -> acme.submit(e -> "x"))
                .isInstanceOf(PartitionRecoveringException.class);

        acme.triggerRecovery();
        assertThat(loads.get()).isEqualTo(1);
        assertThat(acme.state()).isEqualTo(InstrumentPartition.State.ACTIVE);
        assertThat(acme.latestSnapshot().asOfEngineSeq()).isEqualTo(42L);

        // Stopped partition must never be resurrected by triggerRecovery().
        acme.stop();
        assertThat(acme.triggerRecovery()).isFalse();
        assertThat(acme.state()).isEqualTo(InstrumentPartition.State.STOPPED);
    }

    @Test
    void detectsAmbiguousCommitFailuresIncludingTransactionSystemAndSqlState() {
        assertThat(ExchangeService.isAmbiguousCommitFailure(
                new org.springframework.transaction.TransactionSystemException("commit failed"))).isTrue();
        assertThat(ExchangeService.isAmbiguousCommitFailure(
                new RuntimeException(new java.sql.SQLException("conn reset", "08006")))).isTrue();
        assertThat(ExchangeService.isAmbiguousCommitFailure(
                new RuntimeException(new java.sql.SQLException("admin shutdown", "57P01")))).isTrue();
        assertThat(ExchangeService.isAmbiguousCommitFailure(
                new org.springframework.dao.DuplicateKeyException("uq violation"))).isFalse();
        assertThat(ExchangeService.isAmbiguousCommitFailure(
                new IllegalArgumentException("bad arg"))).isFalse();
    }

    @Test
    void failedPersistenceRollbackDoesNotPublishUncommittedSnapshot() throws Exception {
        InstrumentPartition acme = new InstrumentPartition(
                "ACME", new MatchingEngine(ACME, FIXED_CLOCK), 4, 50, 1000L,
                () -> new MatchingEngine(ACME, FIXED_CLOCK));
        acme.start();
        try {
            var future = acme.submit(e -> {
                CommandResult res = e.submitLimit(
                        "trader-a", "o1", HASH, OrderSide.BUY, TimeInForce.GTC, 100L, 10L, "c1");
                res.stagedDelta().rollback();
                throw new IllegalStateException("simulated DB failure");
            });
            assertThatThrownBy(() -> future.get(2, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(IllegalStateException.class);
            assertThat(acme.latestSnapshot().asOfEngineSeq()).isZero();
            assertThat(acme.latestSnapshot().bids()).isEmpty();
        } finally {
            acme.stop();
        }
    }
}
