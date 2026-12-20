package com.nischay.exchange.persistence;

import com.nischay.exchange.domain.Order;
import com.nischay.exchange.engine.CommandResult;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atomic single-transaction persistence writer (ADR-0003).
 *
 * <p>Commits the taker/canceled/rejected order, all mutated maker orders
 * (never touching {@code accepted_engine_seq}), all executions, all append-only
 * {@code order_events}, and {@code instruments.last_engine_seq} in one PostgreSQL
 * ACID transaction. Eliminates dual-writes.
 */
@Service
public class CommandPersistenceService {

    private final InstrumentRepository instrumentRepository;
    private final OrderRepository orderRepository;
    private final ExecutionRepository executionRepository;
    private final OrderEventRepository orderEventRepository;

    public CommandPersistenceService(
            InstrumentRepository instrumentRepository,
            OrderRepository orderRepository,
            ExecutionRepository executionRepository,
            OrderEventRepository orderEventRepository
    ) {
        this.instrumentRepository = Objects.requireNonNull(instrumentRepository);
        this.orderRepository = Objects.requireNonNull(orderRepository);
        this.executionRepository = Objects.requireNonNull(executionRepository);
        this.orderEventRepository = Objects.requireNonNull(orderEventRepository);
    }

    @Transactional
    public void commitSubmit(long instrumentId, CommandResult result, Instant now) {
        Objects.requireNonNull(result, "result must not be null");
        Objects.requireNonNull(now, "now must not be null");

        orderRepository.insert(result.order());
        for (Order maker : result.affectedMakers()) {
            orderRepository.updateMutableFields(maker);
        }
        if (!result.executions().isEmpty()) {
            executionRepository.insertAll(result.executions());
        }
        if (!result.events().isEmpty()) {
            orderEventRepository.insertAll(result.events());
        }
        instrumentRepository.updateLastEngineSeq(instrumentId, result.engineSeq(), now);
    }

    @Transactional
    public void commitCancel(long instrumentId, CommandResult result, Instant now) {
        Objects.requireNonNull(result, "result must not be null");
        Objects.requireNonNull(now, "now must not be null");

        orderRepository.updateMutableFields(result.order());
        if (!result.events().isEmpty()) {
            orderEventRepository.insertAll(result.events());
        }
        instrumentRepository.updateLastEngineSeq(instrumentId, result.engineSeq(), now);
    }
}
