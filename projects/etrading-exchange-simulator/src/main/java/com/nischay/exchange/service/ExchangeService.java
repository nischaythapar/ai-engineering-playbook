package com.nischay.exchange.service;

import com.nischay.exchange.config.ExchangeProperties;
import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.engine.CancelOutcome;
import com.nischay.exchange.engine.CommandResult;
import com.nischay.exchange.engine.EngineEvent;
import com.nischay.exchange.engine.MatchingEngine;
import com.nischay.exchange.engine.OrderBook;
import com.nischay.exchange.persistence.CommandPersistenceService;
import com.nischay.exchange.persistence.ExecutionRepository;
import com.nischay.exchange.persistence.InstrumentRepository;
import com.nischay.exchange.persistence.OrderEventRepository;
import com.nischay.exchange.persistence.OrderRepository;
import com.nischay.exchange.service.ServiceExceptions.IdempotencyConflictException;
import com.nischay.exchange.service.ServiceExceptions.InstrumentNotFoundException;
import com.nischay.exchange.service.ServiceExceptions.OrderAccessDeniedException;
import com.nischay.exchange.service.ServiceExceptions.OrderNotCancelableException;
import com.nischay.exchange.service.ServiceExceptions.OrderNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import java.sql.SQLException;

/**
 * Orchestrates per-instrument single-writer partitions, idempotency, atomic persistence,
 * startup crash recovery, and read queries (ADR-0001, ADR-0003, ADR-0005).
 */
@Service
public class ExchangeService implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ExchangeService.class);

    public record OrderDetail(Order order, List<EngineEvent> events) {
    }

    public record OrderPage(List<Order> orders, String nextCursor) {
    }

    public record TradePage(Symbol symbol, List<Execution> trades, String nextCursor) {
    }

    private final InstrumentRepository instrumentRepository;
    private final OrderRepository orderRepository;
    private final ExecutionRepository executionRepository;
    private final OrderEventRepository orderEventRepository;
    private final CommandPersistenceService commandPersistenceService;
    private final ExchangeProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    private final Map<Long, InstrumentPartition> partitionsById = new ConcurrentHashMap<>();
    private final Map<Symbol, Instrument> instrumentsBySymbol = new ConcurrentHashMap<>();
    private final Map<Long, Symbol> symbolsById = new ConcurrentHashMap<>();
    private volatile boolean running;

    public ExchangeService(
            InstrumentRepository instrumentRepository,
            OrderRepository orderRepository,
            ExecutionRepository executionRepository,
            OrderEventRepository orderEventRepository,
            CommandPersistenceService commandPersistenceService,
            ExchangeProperties properties,
            Clock clock,
            ApplicationEventPublisher eventPublisher
    ) {
        this.instrumentRepository = Objects.requireNonNull(instrumentRepository);
        this.orderRepository = Objects.requireNonNull(orderRepository);
        this.executionRepository = Objects.requireNonNull(executionRepository);
        this.orderEventRepository = Objects.requireNonNull(orderEventRepository);
        this.commandPersistenceService = Objects.requireNonNull(commandPersistenceService);
        this.properties = Objects.requireNonNull(properties);
        this.clock = Objects.requireNonNull(clock);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
    }

    @Override
    public void start() {
        AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
        List<InstrumentRepository.InstrumentState> catalog = instrumentRepository.findAll();
        for (InstrumentRepository.InstrumentState entry : catalog) {
            Instrument inst = entry.instrument();
            MatchingEngine rebuilt = rebuildEngineFromDb(inst.instrumentId());
            InstrumentPartition partition = new InstrumentPartition(
                    inst.symbol().value(),
                    rebuilt,
                    properties.commandQueueCapacity(),
                    properties.maxBookDepth(),
                    properties.shutdownDrainTimeoutMs(),
                    () -> rebuildEngineFromDb(inst.instrumentId())
            );
            instrumentsBySymbol.put(inst.symbol(), inst);
            symbolsById.put(inst.instrumentId(), inst.symbol());
            partitionsById.put(inst.instrumentId(), partition);
            partition.start();
            log.info("Started partition {} at engineSeq={} with {} resting orders",
                    inst.symbol(), rebuilt.lastEngineSeq(), rebuilt.orderBook().totalRestingOrders());
        }
        running = true;
        AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
    }

    @Override
    public void stop() {
        AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
        for (InstrumentPartition partition : partitionsById.values()) {
            partition.stop();
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Rebuilds an instrument's order book strictly from persisted open orders ordered by accepted_engine_seq ASC. */
    public MatchingEngine rebuildEngineFromDb(long instrumentId) {
        InstrumentRepository.InstrumentState state = instrumentRepository.findById(instrumentId)
                .orElseThrow(() -> new IllegalStateException("Instrument missing during recovery: " + instrumentId));
        OrderBook book = new OrderBook(state.instrument());
        List<Order> openOrders = orderRepository.findOpenOrdersByInstrument(instrumentId);
        for (Order open : openOrders) {
            book.addRestingOrder(open);
        }
        return new MatchingEngine(state.instrument(), book, clock, state.lastEngineSeq());
    }

    public SubmitOutcome submitOrder(
            String traderId,
            String clientOrderId,
            Symbol symbol,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity,
            String correlationId
    ) {
        // Unknown symbol: 404 unpersisted, consumes zero engineSeq (F-01).
        Instrument instrument = instrumentsBySymbol.get(symbol);
        if (instrument == null) {
            throw new InstrumentNotFoundException(symbol.value());
        }
        String requestHash = RequestHasher.hashOrderRequest(
                symbol, side, orderType, timeInForce, priceTicks, quantity);

        // Fast idempotency pre-check before touching the writer queue.
        Optional<Order> existing = orderRepository.findByTraderAndClientOrderId(traderId, clientOrderId);
        if (existing.isPresent()) {
            return resolveIdempotentReplay(existing.get(), clientOrderId, requestHash);
        }

        InstrumentPartition partition = partitionsById.get(instrument.instrumentId());
        try {
            return partition.submit(engine -> executeSubmitOnWriter(
                    partition, instrument.instrumentId(), engine,
                    traderId, clientOrderId, requestHash,
                    side, orderType, timeInForce, priceTicks, quantity, correlationId
            )).join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        }
    }

    public Order cancelOrder(OrderId orderId, String traderId, String correlationId) {
        Order existing = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId.toString()));
        if (!existing.traderId().equals(traderId)) {
            throw new OrderAccessDeniedException(orderId.toString());
        }
        if (existing.status().isTerminal()) {
            throw new OrderNotCancelableException(orderId.toString(), existing.status().name());
        }

        InstrumentPartition partition = partitionsById.get(existing.instrumentId());
        try {
            return partition.submit(engine -> executeCancelOnWriter(
                    partition, existing.instrumentId(), engine, orderId, traderId, correlationId
            )).join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        }
    }

    public List<Instrument> listInstruments() {
        return instrumentRepository.findAll().stream()
                .map(InstrumentRepository.InstrumentState::instrument)
                .toList();
    }

    public Instrument getInstrument(Symbol symbol) {
        Instrument instrument = instrumentsBySymbol.get(symbol);
        if (instrument == null) {
            throw new InstrumentNotFoundException(symbol.value());
        }
        return instrument;
    }

    public Symbol getSymbolByInstrumentId(long instrumentId) {
        Symbol cached = symbolsById.get(instrumentId);
        if (cached != null) {
            return cached;
        }
        return instrumentRepository.findById(instrumentId)
                .map(state -> state.instrument().symbol())
                .orElseThrow(() -> new IllegalStateException("Instrument missing for id: " + instrumentId));
    }

    /** Lists a trader's orders newest-first with optional symbol/status filters and keyset cursor ({@code GAP-04}). */
    public OrderPage listOrders(
            String traderId,
            Symbol symbol,
            List<OrderStatus> statuses,
            String cursorToken,
            int limit
    ) {
        Long instrumentId = symbol == null ? null : getInstrument(symbol).instrumentId();
        OrderCursor cursor = (cursorToken == null || cursorToken.isBlank())
                ? null : OrderCursor.decode(cursorToken);
        List<Order> rows = orderRepository.findByTraderCursor(
                traderId,
                instrumentId,
                statuses,
                cursor == null ? null : cursor.createdAt(),
                cursor == null ? null : cursor.orderId(),
                limit + 1
        );
        boolean hasMore = rows.size() > limit;
        List<Order> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = hasMore
                ? new OrderCursor(
                        pageRows.get(pageRows.size() - 1).createdAt(),
                        pageRows.get(pageRows.size() - 1).orderId().value()
                ).encode()
                : null;
        return new OrderPage(pageRows, nextCursor);
    }

    /** Lock-free read of the latest published immutable order book snapshot (zero DB calls). */
    public OrderBookSnapshot getOrderBookSnapshot(Symbol symbol, int depth) {
        if (depth < 1) {
            throw new IllegalArgumentException("depth must be >= 1, got: " + depth);
        }
        Instrument instrument = getInstrument(symbol);
        OrderBookSnapshot full = partitionsById.get(instrument.instrumentId()).latestSnapshot();
        if (depth >= full.bids().size() && depth >= full.asks().size()) {
            return full;
        }
        return new OrderBookSnapshot(
                full.symbol(),
                full.tickScale(),
                full.asOfEngineSeq(),
                full.bestBidTicks(),
                full.bestAskTicks(),
                full.bids().subList(0, Math.min(depth, full.bids().size())),
                full.asks().subList(0, Math.min(depth, full.asks().size())),
                full.capturedAt()
        );
    }

    public OrderDetail getOrder(OrderId orderId, String traderId, boolean includeEvents) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId.toString()));
        if (!order.traderId().equals(traderId)) {
            throw new OrderAccessDeniedException(orderId.toString());
        }
        List<EngineEvent> events = includeEvents ? orderEventRepository.findByOrderId(orderId) : List.of();
        return new OrderDetail(order, events);
    }

    public TradePage getTrades(Symbol symbol, String cursorToken, int limit) {
        Instrument instrument = getInstrument(symbol);
        TradeCursor cursor = (cursorToken == null || cursorToken.isBlank())
                ? null : TradeCursor.decode(cursorToken);
        List<Execution> rows = executionRepository.findByInstrumentCursor(
                instrument.instrumentId(),
                cursor == null ? null : cursor.engineSeq(),
                cursor == null ? null : cursor.fillIndex(),
                limit + 1
        );
        boolean hasMore = rows.size() > limit;
        List<Execution> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = hasMore
                ? new TradeCursor(
                        pageRows.get(pageRows.size() - 1).engineSeq(),
                        pageRows.get(pageRows.size() - 1).fillIndex()
                ).encode()
                : null;
        return new TradePage(symbol, pageRows, nextCursor);
    }

    private SubmitOutcome executeSubmitOnWriter(
            InstrumentPartition partition,
            long instrumentId,
            MatchingEngine engine,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity,
            String correlationId
    ) {
        // Authoritative idempotency check inside single-writer thread prevents concurrent
        // resting LIMIT duplicates from throwing IllegalStateException in MatchingEngine (Critical #1).
        Optional<Order> alreadyCommitted = orderRepository.findByTraderAndClientOrderId(traderId, clientOrderId);
        if (alreadyCommitted.isPresent()) {
            return resolveIdempotentReplay(alreadyCommitted.get(), clientOrderId, requestHash);
        }

        CommandResult result = (orderType == OrderType.LIMIT)
                ? engine.submitLimit(traderId, clientOrderId, requestHash, side, timeInForce, priceTicks, quantity, correlationId)
                : engine.submitMarket(traderId, clientOrderId, requestHash, side, timeInForce, priceTicks, quantity, correlationId);
        try {
            commandPersistenceService.commitSubmit(instrumentId, result, Instant.now(clock));
            result.stagedDelta().commit();
            partition.publishSnapshot();
            return new SubmitOutcome(
                    result.order(),
                    result.executions(),
                    false,
                    result.order().status() == OrderStatus.REJECTED
            );
        } catch (DuplicateKeyException dup) {
            result.stagedDelta().rollback();
            Order winner = orderRepository.findByTraderAndClientOrderId(traderId, clientOrderId)
                    .orElseThrow(() -> dup);
            return resolveIdempotentReplay(winner, clientOrderId, requestHash);
        } catch (RuntimeException ex) {
            if (isAmbiguousCommitFailure(ex)) {
                partition.triggerRecovery();
            } else {
                result.stagedDelta().rollback();
            }
            throw ex;
        }
    }

    private Order executeCancelOnWriter(
            InstrumentPartition partition,
            long instrumentId,
            MatchingEngine engine,
            OrderId orderId,
            String traderId,
            String correlationId
    ) {
        CommandResult result = engine.cancelOrder(orderId, traderId, correlationId);
        if (result.cancelOutcome() == CancelOutcome.NOT_FOUND) {
            Order current = orderRepository.findById(orderId)
                    .orElseThrow(() -> new OrderNotFoundException(orderId.toString()));
            throw new OrderNotCancelableException(orderId.toString(), current.status().name());
        }
        if (result.cancelOutcome() == CancelOutcome.ACCESS_DENIED) {
            throw new OrderAccessDeniedException(orderId.toString());
        }
        try {
            commandPersistenceService.commitCancel(instrumentId, result, Instant.now(clock));
            result.stagedDelta().commit();
            partition.publishSnapshot();
            return result.order();
        } catch (RuntimeException ex) {
            if (isAmbiguousCommitFailure(ex)) {
                partition.triggerRecovery();
            } else {
                result.stagedDelta().rollback();
            }
            throw ex;
        }
    }

    private SubmitOutcome resolveIdempotentReplay(Order existing, String clientOrderId, String requestHash) {
        if (!existing.requestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(clientOrderId);
        }
        List<Execution> fills = executionRepository.findByOrderId(existing.orderId());
        return new SubmitOutcome(existing, fills, true, existing.status() == OrderStatus.REJECTED);
    }

    static boolean isAmbiguousCommitFailure(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof DataAccessResourceFailureException
                    || cursor instanceof QueryTimeoutException
                    || cursor instanceof TransientDataAccessException
                    || cursor instanceof CannotCreateTransactionException
                    || cursor instanceof TransactionSystemException) {
                return true;
            }
            if (cursor instanceof SQLException sqlEx) {
                String sqlState = sqlEx.getSQLState();
                if (sqlState != null && (sqlState.startsWith("08")
                        || "57P01".equals(sqlState)
                        || "57P02".equals(sqlState)
                        || "57P03".equals(sqlState))) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
