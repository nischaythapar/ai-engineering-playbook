package com.nischay.exchange.engine;

import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Order;
import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of processing one command through {@link MatchingEngine}.
 */
public record CommandResult(
        Order order,
        List<Order> affectedMakers,
        List<Execution> executions,
        List<EngineEvent> events,
        long engineSeq,
        CancelOutcome cancelOutcome,
        StagedDelta stagedDelta
) {

    public CommandResult {
        affectedMakers = List.copyOf(Objects.requireNonNull(affectedMakers, "affectedMakers must not be null"));
        executions = List.copyOf(Objects.requireNonNull(executions, "executions must not be null"));
        events = List.copyOf(Objects.requireNonNull(events, "events must not be null"));
        Objects.requireNonNull(stagedDelta, "stagedDelta must not be null");
    }
}
