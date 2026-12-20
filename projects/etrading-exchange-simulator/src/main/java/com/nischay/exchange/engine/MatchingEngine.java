package com.nischay.exchange.engine;

import com.nischay.exchange.domain.CancelReason;
import com.nischay.exchange.domain.EventType;
import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Quantity;
import com.nischay.exchange.domain.RejectReason;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.domain.TradeId;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-Java deterministic single-writer matching engine for one {@link Instrument}.
 *
 * <p>Matching guarantees:
 * <ul>
 *   <li>Strict price-time priority (best opposing price, lowest {@code acceptedEngineSeq}).</li>
 *   <li>Wall-clock timestamps from {@link Clock} are metadata only — never break ties.</li>
 *   <li>Execution price is always the resting (maker) order's price.</li>
 *   <li>{@code MARKET} orders execute with {@code IOC} semantics and never rest.</li>
 *   <li>Deterministic {@link OrderId} and {@link TradeId} generation across replays.</li>
 *   <li>Every persisted command (including known-instrument rejections) consumes a monotonic
 *       {@code engineSeq} and returns a reversible {@link StagedDelta}.</li>
 * </ul>
 */
public final class MatchingEngine {

    private final Instrument instrument;
    private final OrderBook orderBook;
    private final Clock clock;
    private long lastEngineSeq;

    public MatchingEngine(Instrument instrument, Clock clock) {
        this(instrument, new OrderBook(instrument), clock, 0L);
    }

    public MatchingEngine(Instrument instrument, OrderBook orderBook, Clock clock, long initialEngineSeq) {
        this.instrument = Objects.requireNonNull(instrument, "instrument must not be null");
        this.orderBook = Objects.requireNonNull(orderBook, "orderBook must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (orderBook.instrument().instrumentId() != instrument.instrumentId()) {
            throw new IllegalArgumentException("OrderBook instrument does not match MatchingEngine instrument");
        }
        if (initialEngineSeq < 0) {
            throw new IllegalArgumentException("initialEngineSeq must be >= 0, got: " + initialEngineSeq);
        }
        this.lastEngineSeq = initialEngineSeq;
    }

    public Instrument instrument() {
        return instrument;
    }

    public OrderBook orderBook() {
        return orderBook;
    }

    public long lastEngineSeq() {
        return lastEngineSeq;
    }

    void restoreLastEngineSeq(long seq) {
        this.lastEngineSeq = seq;
    }

    public OrderBookSnapshot snapshot(int maxDepth) {
        return orderBook.snapshot(lastEngineSeq, maxDepth, Instant.now(clock));
    }

    public CommandResult submitLimit(
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity,
            String correlationId
    ) {
        return submit(traderId, clientOrderId, requestHash, side,
                OrderType.LIMIT, timeInForce, priceTicks, quantity, correlationId);
    }

    public CommandResult submitMarket(
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity,
            String correlationId
    ) {
        return submit(traderId, clientOrderId, requestHash, side,
                OrderType.MARKET, timeInForce, priceTicks, quantity, correlationId);
    }

    private CommandResult submit(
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
        Objects.requireNonNull(side, "side must not be null");
        Objects.requireNonNull(orderType, "orderType must not be null");
        Objects.requireNonNull(timeInForce, "timeInForce must not be null");
        if (quantity <= 0L) {
            // Syntactic invalid quantity matches API 400 VALIDATION_FAILED (never persisted, no engineSeq).
            throw new IllegalArgumentException("quantity must be > 0, got: " + quantity);
        }

        OrderId orderId = OrderId.deterministic(traderId, clientOrderId);
        Instant now = Instant.now(clock);
        long prevSeq = lastEngineSeq;
        long engineSeq = Math.addExact(prevSeq, 1L);
        StagedDelta delta = new StagedDelta(orderBook, this, prevSeq);
        List<EngineEvent> events = new ArrayList<>();

        Optional<RejectReason> rejection = instrument.validateOrder(orderType, timeInForce, priceTicks, quantity);
        if (rejection.isPresent()) {
            PriceTicks wrappedPrice = (priceTicks != null && priceTicks > 0) ? PriceTicks.of(priceTicks) : null;
            Order rejected = Order.createRejected(
                    orderId, instrument.instrumentId(), traderId, clientOrderId, requestHash,
                    side, orderType, timeInForce, wrappedPrice,
                    quantity, rejection.get(), engineSeq, now
            );
            lastEngineSeq = engineSeq;
            events.add(new EngineEvent(
                    instrument.instrumentId(), engineSeq, 0, orderId,
                    EventType.ORDER_REJECTED,
                    "{\"schemaVersion\":1,\"reason\":\"" + rejection.get().name() + "\"}",
                    correlationId, now
            ));
            return new CommandResult(rejected, List.of(), List.of(), events, engineSeq, null, delta);
        }

        if (orderBook.containsOrder(orderId)) {
            throw new IllegalStateException("Duplicate active orderId in engine: " + orderId);
        }

        long remaining = quantity;
        long filled = 0L;
        int fillIndex = 0;
        int eventIndex = 0;
        List<Execution> executions = new ArrayList<>();
        List<Order> affectedMakers = new ArrayList<>();
        OrderSide opposingSide = side.opposite();

        events.add(new EngineEvent(
                instrument.instrumentId(), engineSeq, eventIndex++, orderId,
                EventType.ORDER_ACCEPTED,
                "{\"schemaVersion\":1,\"side\":\"" + side.name() + "\",\"type\":\"" + orderType.name()
                        + "\",\"qty\":" + quantity + "}",
                correlationId, now
        ));

        while (remaining > 0L) {
            PriceLevel bestLevel = orderBook.bestLevel(opposingSide);
            if (bestLevel == null) {
                break;
            }
            if (orderType == OrderType.LIMIT && !crosses(side, priceTicks, bestLevel.priceTicks().value())) {
                break;
            }

            Order maker = bestLevel.peekOldest();
            if (engineSeq < maker.lastEngineSeq()) {
                throw new IllegalStateException(
                        "Engine sequence (" + engineSeq + ") precedes maker lastEngineSeq ("
                                + maker.lastEngineSeq() + ")");
            }
            Order makerUndoSnapshot = copyOrder(maker);
            long fillQty = Math.min(remaining, maker.remainingQty());
            PriceTicks execPrice = bestLevel.priceTicks(); // Always maker price

            boolean makerWillFill = (fillQty == maker.remainingQty());
            if (makerWillFill) {
                orderBook.popBestOrder(opposingSide);
                delta.recordPoppedMaker(makerUndoSnapshot);
            } else {
                orderBook.recordMakerPartialFill(maker, fillQty);
                delta.recordPartiallyFilledMaker(makerUndoSnapshot);
            }

            maker.applyFill(fillQty, engineSeq, now);
            affectedMakers.add(maker);

            OrderId buyId = (side == OrderSide.BUY) ? orderId : maker.orderId();
            OrderId sellId = (side == OrderSide.SELL) ? orderId : maker.orderId();
            TradeId tradeId = TradeId.deterministic(instrument.instrumentId(), engineSeq, fillIndex);
            Execution execution = new Execution(
                    tradeId, instrument.instrumentId(), engineSeq, fillIndex,
                    buyId, sellId, orderId, maker.orderId(),
                    side, execPrice, Quantity.of(fillQty), now
            );
            executions.add(execution);

            events.add(new EngineEvent(
                    instrument.instrumentId(), engineSeq, eventIndex++, orderId,
                    EventType.TRADE_EXECUTED,
                    "{\"schemaVersion\":1,\"tradeId\":\"" + tradeId + "\",\"priceTicks\":"
                            + execPrice.value() + ",\"qty\":" + fillQty + ",\"makerOrderId\":\""
                            + maker.orderId() + "\"}",
                    correlationId, now
            ));
            events.add(new EngineEvent(
                    instrument.instrumentId(), engineSeq, eventIndex++, maker.orderId(),
                    maker.status() == OrderStatus.FILLED
                            ? EventType.ORDER_FILLED
                            : EventType.ORDER_PARTIALLY_FILLED,
                    "{\"schemaVersion\":1,\"filledQty\":" + maker.filledQty()
                            + ",\"remainingQty\":" + maker.remainingQty() + "}",
                    correlationId, now
            ));

            filled = Math.addExact(filled, fillQty);
            remaining = Math.subtractExact(remaining, fillQty);
            fillIndex++;
        }

        Order taker;
        if (orderType == OrderType.MARKET) {
            taker = Order.createAcceptedMarketOutcome(
                    orderId, instrument.instrumentId(), traderId, clientOrderId, requestHash,
                    side, quantity, filled, engineSeq, now
            );
            events.add(new EngineEvent(
                    instrument.instrumentId(), engineSeq, eventIndex, orderId,
                    taker.status() == OrderStatus.FILLED ? EventType.ORDER_FILLED : EventType.ORDER_CANCELED,
                    taker.status() == OrderStatus.FILLED
                            ? "{\"schemaVersion\":1,\"filledQty\":" + filled + ",\"remainingQty\":0}"
                            : "{\"schemaVersion\":1,\"reason\":\"" + taker.cancelReason().name()
                                    + "\",\"filledQty\":" + filled + ",\"canceledQty\":" + taker.canceledQty() + "}",
                    correlationId, now
            ));
        } else {
            taker = Order.acceptNewLimit(
                    orderId, instrument.instrumentId(), traderId, clientOrderId, requestHash,
                    side, PriceTicks.of(priceTicks), quantity, engineSeq, now
            );
            if (filled > 0L) {
                taker.applyFill(filled, engineSeq, now);
                events.add(new EngineEvent(
                        instrument.instrumentId(), engineSeq, eventIndex, orderId,
                        taker.status() == OrderStatus.FILLED
                                ? EventType.ORDER_FILLED
                                : EventType.ORDER_PARTIALLY_FILLED,
                        "{\"schemaVersion\":1,\"filledQty\":" + taker.filledQty()
                                + ",\"remainingQty\":" + taker.remainingQty() + "}",
                        correlationId, now
                ));
            }
            if (taker.status().isActive()) {
                orderBook.addRestingOrder(taker);
                delta.recordInsertedOrder(orderId);
            }
        }

        lastEngineSeq = engineSeq;
        return new CommandResult(taker, affectedMakers, executions, events, engineSeq, null, delta);
    }

    /**
     * Cancels an active resting order owned by {@code traderId}.
     * Terminal orders are not retained in unbounded engine memory; callers check persistence
     * to distinguish {@code 404 NOT_FOUND} vs {@code 403 ACCESS_DENIED} vs {@code 409 NOT_CANCELABLE}.
     */
    public CommandResult cancelOrder(OrderId orderId, String traderId, String correlationId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(traderId, "traderId must not be null");

        Optional<Order> maybeOrder = orderBook.findOrder(orderId);
        if (maybeOrder.isEmpty()) {
            return new CommandResult(null, List.of(), List.of(), List.of(),
                    lastEngineSeq, CancelOutcome.NOT_FOUND, StagedDelta.noOp(orderBook, this, lastEngineSeq));
        }

        Order order = maybeOrder.get();
        if (!order.traderId().equals(traderId)) {
            return new CommandResult(order, List.of(), List.of(), List.of(),
                    lastEngineSeq, CancelOutcome.ACCESS_DENIED, StagedDelta.noOp(orderBook, this, lastEngineSeq));
        }

        Instant now = Instant.now(clock);
        long prevSeq = lastEngineSeq;
        long engineSeq = Math.addExact(prevSeq, 1L);
        Order undoSnapshot = copyOrder(order);
        PriceLevel.RemovedOrder removed = orderBook.removeOrder(orderId);

        StagedDelta delta = new StagedDelta(orderBook, this, prevSeq);
        delta.recordCanceledOrder(undoSnapshot, removed.fifoIndex());

        order.cancel(CancelReason.USER_REQUESTED, engineSeq, now);
        lastEngineSeq = engineSeq;

        EngineEvent event = new EngineEvent(
                instrument.instrumentId(), engineSeq, 0, orderId,
                EventType.ORDER_CANCELED,
                "{\"schemaVersion\":1,\"reason\":\"USER_REQUESTED\",\"filledQty\":"
                        + order.filledQty() + ",\"canceledQty\":" + order.canceledQty() + "}",
                correlationId, now
        );
        return new CommandResult(order, List.of(), List.of(), List.of(event),
                engineSeq, CancelOutcome.OK, delta);
    }

    private static boolean crosses(OrderSide aggressorSide, long limitPriceTicks, long restingPriceTicks) {
        return aggressorSide == OrderSide.BUY
                ? limitPriceTicks >= restingPriceTicks
                : limitPriceTicks <= restingPriceTicks;
    }

    private static Order copyOrder(Order source) {
        return Order.reconstitute(
                source.orderId(),
                source.instrumentId(),
                source.traderId(),
                source.clientOrderId(),
                source.requestHash(),
                source.side(),
                source.orderType(),
                source.timeInForce(),
                source.priceTicks(),
                source.originalQty(),
                source.filledQty(),
                source.remainingQty(),
                source.canceledQty(),
                source.status(),
                source.rejectReason(),
                source.cancelReason(),
                source.acceptedEngineSeq(),
                source.lastEngineSeq(),
                source.createdAt(),
                source.updatedAt()
        );
    }
}
