package com.nischay.exchange.service;

import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.engine.MatchingEngine;
import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.ServiceExceptions.QueueFullException;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Single-writer partition owning exactly one {@link MatchingEngine}, one bounded command queue,
 * one dedicated platform writer thread, and one lock-free {@link AtomicReference} snapshot
 * (ADR-0001).
 */
public final class InstrumentPartition {

    private static final Logger log = LoggerFactory.getLogger(InstrumentPartition.class);

    public enum State {
        STARTING,
        ACTIVE,
        RECOVERING,
        STOPPED
    }

    private final String symbol;
    private final int maxSnapshotDepth;
    private final BlockingQueue<Runnable> queue;
    private final AtomicReference<OrderBookSnapshot> latestSnapshot = new AtomicReference<>();
    private final Supplier<MatchingEngine> recoveryLoader;
    private final long shutdownDrainTimeoutMs;
    private final Object stateLock = new Object();
    private final AtomicBoolean recoveryInProgress = new AtomicBoolean(false);

    private volatile MatchingEngine engine;
    private volatile State state = State.STARTING;
    private volatile boolean recoveryPending;
    private Thread writerThread;

    public InstrumentPartition(
            String symbol,
            MatchingEngine initialEngine,
            int queueCapacity,
            int maxSnapshotDepth,
            long shutdownDrainTimeoutMs,
            Supplier<MatchingEngine> recoveryLoader
    ) {
        this.symbol = Objects.requireNonNull(symbol, "symbol must not be null");
        this.engine = Objects.requireNonNull(initialEngine, "initialEngine must not be null");
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be >= 1");
        }
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.maxSnapshotDepth = maxSnapshotDepth;
        this.shutdownDrainTimeoutMs = shutdownDrainTimeoutMs;
        this.recoveryLoader = Objects.requireNonNull(recoveryLoader, "recoveryLoader must not be null");
        this.latestSnapshot.set(initialEngine.snapshot(maxSnapshotDepth));
    }

    public synchronized void start() {
        if (writerThread != null) {
            return;
        }
        state = State.ACTIVE;
        writerThread = Thread.ofPlatform()
                .name("exchange-writer-" + symbol)
                .daemon(false)
                .start(this::runLoop);
    }

    public State state() {
        return state;
    }

    public int queueDepth() {
        return queue.size();
    }

    public OrderBookSnapshot latestSnapshot() {
        return latestSnapshot.get();
    }

    /**
     * Submits a command to this instrument's bounded queue and awaits completion.
     * Fails fast with {@link QueueFullException} or {@link PartitionRecoveringException}.
     */
    public <T> CompletableFuture<T> submit(Function<MatchingEngine, T> task) {
        Objects.requireNonNull(task, "task must not be null");
        State current = state;
        if (current == State.RECOVERING || current == State.STARTING) {
            throw new PartitionRecoveringException(symbol);
        }
        if (current == State.STOPPED) {
            throw new PartitionRecoveringException(symbol);
        }

        CompletableFuture<T> future = new CompletableFuture<>();
        Runnable envelope = () -> {
            if (state != State.ACTIVE) {
                future.completeExceptionally(new PartitionRecoveringException(symbol));
                return;
            }
            try {
                T result = task.apply(engine);
                future.complete(result);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        };
        if (!queue.offer(envelope)) {
            throw new QueueFullException(symbol);
        }
        return future;
    }

    /** Publishes a fresh immutable snapshot (called ONLY on the writer thread after DB COMMIT). */
    public void publishSnapshot() {
        latestSnapshot.set(engine.snapshot(maxSnapshotDepth));
    }

    /**
     * Marks this partition {@code RECOVERING} and executes authoritative reload from PostgreSQL.
     * Never resurrects a {@code STOPPED} partition. If reload fails transiently, keeps
     * {@code recoveryPending=true} so the writer loop retries with backoff rather than wedging.
     */
    public boolean triggerRecovery() {
        synchronized (stateLock) {
            if (state == State.STOPPED) {
                return false;
            }
            state = State.RECOVERING;
            recoveryPending = true;
        }
        if (!recoveryInProgress.compareAndSet(false, true)) {
            return false;
        }
        try {
            MatchingEngine rebuilt = recoveryLoader.get();
            synchronized (stateLock) {
                if (state == State.STOPPED) {
                    return false;
                }
                this.engine = rebuilt;
                this.latestSnapshot.set(rebuilt.snapshot(maxSnapshotDepth));
                this.recoveryPending = false;
                this.state = State.ACTIVE;
            }
            log.info("Recovered instrument partition {} at engineSeq={}", symbol, rebuilt.lastEngineSeq());
            return true;
        } catch (RuntimeException e) {
            log.error("Failed to recover instrument partition {}; will retry in writer loop", symbol, e);
            return false;
        } finally {
            recoveryInProgress.set(false);
        }
    }

    public void stop() {
        Thread t;
        synchronized (stateLock) {
            state = State.STOPPED;
            recoveryPending = false;
            t = writerThread;
        }
        if (t == null) {
            return;
        }
        long deadline = System.currentTimeMillis() + shutdownDrainTimeoutMs;
        try {
            while (!queue.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L);
            }
            t.interrupt();
            long remaining = Math.max(100L, deadline - System.currentTimeMillis());
            t.join(remaining);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void runLoop() {
        while (state != State.STOPPED || !queue.isEmpty()) {
            try {
                if (recoveryPending && state == State.RECOVERING) {
                    if (!triggerRecovery()) {
                        Thread.sleep(250L);
                    }
                    continue;
                }
                Runnable task = queue.poll(50L, TimeUnit.MILLISECONDS);
                if (task != null) {
                    task.run();
                }
            } catch (InterruptedException e) {
                if (state == State.STOPPED && queue.isEmpty()) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } catch (Throwable t) {
                log.error("Unexpected error in writer loop for {}", symbol, t);
            }
        }
    }
}
