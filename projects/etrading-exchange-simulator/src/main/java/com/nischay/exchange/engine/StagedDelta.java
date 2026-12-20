package com.nischay.exchange.engine;

import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reversible state delta capturing every in-memory mutation performed by one command.
 *
 * <p>On definitive PostgreSQL transaction rollback, {@link #rollback()} restores the
 * {@link OrderBook} and {@link MatchingEngine#lastEngineSeq()} to their exact pre-command
 * state (including exact FIFO queue indices and prior order quantities) so zero ghost
 * orders or phantom fills remain in memory (ADR-0003).
 */
public final class StagedDelta {

    private final OrderBook book;
    private final MatchingEngine engine;
    private final long previousLastEngineSeq;
    private final List<UndoAction> undoActions = new ArrayList<>();
    private boolean finalized;

    StagedDelta(OrderBook book, MatchingEngine engine, long previousLastEngineSeq) {
        this.book = Objects.requireNonNull(book, "book must not be null");
        this.engine = Objects.requireNonNull(engine, "engine must not be null");
        this.previousLastEngineSeq = previousLastEngineSeq;
    }

    static StagedDelta noOp(OrderBook book, MatchingEngine engine, long previousLastEngineSeq) {
        StagedDelta delta = new StagedDelta(book, engine, previousLastEngineSeq);
        delta.finalized = true;
        return delta;
    }

    void recordInsertedOrder(OrderId orderId) {
        undoActions.add(() -> book.removeOrder(orderId));
    }

    void recordPoppedMaker(Order preMutationSnapshot) {
        // Makers are always popped from FIFO head (index 0) during matching.
        undoActions.add(() -> book.restoreOrderAt(preMutationSnapshot, 0));
    }

    void recordPartiallyFilledMaker(Order preMutationSnapshot) {
        undoActions.add(() -> book.replaceActiveOrder(preMutationSnapshot));
    }

    void recordCanceledOrder(Order preMutationSnapshot, int priorFifoIndex) {
        undoActions.add(() -> book.restoreOrderAt(preMutationSnapshot, priorFifoIndex));
    }

    /** Marks the delta durably committed; future commit or rollback attempts throw. */
    public void commit() {
        if (finalized) {
            throw new IllegalStateException("StagedDelta already committed or rolled back");
        }
        this.finalized = true;
        this.undoActions.clear();
    }

    /** Reverts all mutations in exact reverse order and restores {@code lastEngineSeq}. */
    public void rollback() {
        if (finalized) {
            throw new IllegalStateException("StagedDelta already committed or rolled back");
        }
        for (int i = undoActions.size() - 1; i >= 0; i--) {
            undoActions.get(i).undo();
        }
        engine.restoreLastEngineSeq(previousLastEngineSeq);
        this.finalized = true;
        this.undoActions.clear();
    }

    public boolean isFinalized() {
        return finalized;
    }

    @FunctionalInterface
    private interface UndoAction {
        void undo();
    }
}
