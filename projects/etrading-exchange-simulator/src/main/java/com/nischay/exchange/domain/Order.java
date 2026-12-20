package com.nischay.exchange.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Domain entity representing an order and enforcing its lifecycle state machine.
 *
 * <p>No public setters are exposed. All mutations go through explicit domain transitions
 * ({@link #applyFill(long, long, Instant)}, {@link #cancel(CancelReason, long, Instant)})
 * preserving:
 * <ul>
 *   <li>Quantity conservation for accepted orders: {@code original == filled + remaining + canceled}</li>
 *   <li>{@code REJECTED} orders strictly keep {@code filled=0, remaining=0, canceled=0}</li>
 *   <li>{@code acceptedEngineSeq} immutability once accepted (FIFO priority preservation)</li>
 *   <li>{@code MARKET} orders never rest ({@code NEW} or {@code PARTIALLY_FILLED})</li>
 *   <li>Overflow-safe {@link Math#addExact} / {@link Math#subtractExact} arithmetic</li>
 * </ul>
 */
public final class Order {

    private final OrderId orderId;
    private final long instrumentId;
    private final String traderId;
    private final String clientOrderId;
    private final String requestHash;
    private final OrderSide side;
    private final OrderType orderType;
    private final TimeInForce timeInForce;
    private final PriceTicks priceTicks; // null for MARKET
    private final long originalQty;
    private final Long acceptedEngineSeq; // null only for REJECTED; immutable once set
    private final Instant createdAt;

    private long filledQty;
    private long remainingQty;
    private long canceledQty;
    private OrderStatus status;
    private RejectReason rejectReason;
    private CancelReason cancelReason;
    private long lastEngineSeq;
    private Instant updatedAt;

    private Order(
            OrderId orderId,
            long instrumentId,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            PriceTicks priceTicks,
            long originalQty,
            long filledQty,
            long remainingQty,
            long canceledQty,
            OrderStatus status,
            RejectReason rejectReason,
            CancelReason cancelReason,
            Long acceptedEngineSeq,
            long lastEngineSeq,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        if (instrumentId <= 0) {
            throw new IllegalArgumentException("instrumentId must be > 0, got: " + instrumentId);
        }
        this.instrumentId = instrumentId;
        this.traderId = requireNonBlank(traderId, "traderId");
        this.clientOrderId = requireNonBlank(clientOrderId, "clientOrderId");
        this.requestHash = requireNonBlank(requestHash, "requestHash");
        this.side = Objects.requireNonNull(side, "side must not be null");
        this.orderType = Objects.requireNonNull(orderType, "orderType must not be null");
        this.timeInForce = Objects.requireNonNull(timeInForce, "timeInForce must not be null");
        this.priceTicks = priceTicks;
        if (originalQty <= 0) {
            throw new IllegalArgumentException("originalQty must be > 0, got: " + originalQty);
        }
        this.originalQty = originalQty;
        this.filledQty = filledQty;
        this.remainingQty = remainingQty;
        this.canceledQty = canceledQty;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.rejectReason = rejectReason;
        this.cancelReason = cancelReason;
        this.acceptedEngineSeq = acceptedEngineSeq;
        if (lastEngineSeq <= 0) {
            throw new IllegalArgumentException("lastEngineSeq must be > 0, got: " + lastEngineSeq);
        }
        this.lastEngineSeq = lastEngineSeq;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");

        verifyInvariants();
    }

    /** Creates a newly accepted resting LIMIT (GTC) order with zero fills. */
    public static Order acceptNewLimit(
            OrderId orderId,
            long instrumentId,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            PriceTicks priceTicks,
            long originalQty,
            long engineSeq,
            Instant timestamp
    ) {
        Objects.requireNonNull(priceTicks, "priceTicks required for LIMIT order");
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        return new Order(
                orderId, instrumentId, traderId, clientOrderId, requestHash,
                side, OrderType.LIMIT, TimeInForce.GTC, priceTicks,
                originalQty, 0L, originalQty, 0L,
                OrderStatus.NEW, null, null,
                engineSeq, engineSeq, timestamp, timestamp
        );
    }

    /**
     * Creates a terminal accepted MARKET (IOC) order directly after matching completes.
     * MARKET orders can never occupy {@code NEW} or {@code PARTIALLY_FILLED} (F-07).
     */
    public static Order createAcceptedMarketOutcome(
            OrderId orderId,
            long instrumentId,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            long originalQty,
            long filledQty,
            long engineSeq,
            Instant timestamp
    ) {
        if (filledQty < 0 || filledQty > originalQty) {
            throw new IllegalArgumentException(
                    "filledQty (" + filledQty + ") must be between 0 and originalQty (" + originalQty + ")");
        }
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        OrderStatus status;
        long canceledQty;
        CancelReason cancelReason;
        if (filledQty == originalQty) {
            status = OrderStatus.FILLED;
            canceledQty = 0L;
            cancelReason = null;
        } else {
            status = OrderStatus.CANCELED;
            canceledQty = Math.subtractExact(originalQty, filledQty);
            cancelReason = filledQty == 0 ? CancelReason.NO_LIQUIDITY : CancelReason.UNFILLED_REMAINDER;
        }
        return new Order(
                orderId, instrumentId, traderId, clientOrderId, requestHash,
                side, OrderType.MARKET, TimeInForce.IOC, null,
                originalQty, filledQty, 0L, canceledQty,
                status, null, cancelReason,
                engineSeq, engineSeq, timestamp, timestamp
        );
    }

    /** Creates a persisted REJECTED order on a known instrument (never enters book). */
    public static Order createRejected(
            OrderId orderId,
            long instrumentId,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            PriceTicks priceTicks,
            long originalQty,
            RejectReason rejectReason,
            long engineSeq,
            Instant timestamp
    ) {
        Objects.requireNonNull(rejectReason, "rejectReason must not be null");
        if (engineSeq <= 0) {
            throw new IllegalArgumentException("engineSeq must be > 0, got: " + engineSeq);
        }
        return new Order(
                orderId, instrumentId, traderId, clientOrderId, requestHash,
                side, orderType, timeInForce, priceTicks,
                originalQty, 0L, 0L, 0L,
                OrderStatus.REJECTED, rejectReason, null,
                null, engineSeq, timestamp, timestamp
        );
    }

    /** Reconstitutes an order from authoritative persistence without altering invariants. */
    public static Order reconstitute(
            OrderId orderId,
            long instrumentId,
            String traderId,
            String clientOrderId,
            String requestHash,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            PriceTicks priceTicks,
            long originalQty,
            long filledQty,
            long remainingQty,
            long canceledQty,
            OrderStatus status,
            RejectReason rejectReason,
            CancelReason cancelReason,
            Long acceptedEngineSeq,
            long lastEngineSeq,
            Instant createdAt,
            Instant updatedAt
    ) {
        return new Order(
                orderId, instrumentId, traderId, clientOrderId, requestHash,
                side, orderType, timeInForce, priceTicks,
                originalQty, filledQty, remainingQty, canceledQty,
                status, rejectReason, cancelReason,
                acceptedEngineSeq, lastEngineSeq, createdAt, updatedAt
        );
    }

    /**
     * Applies a fill of {@code deltaQty} lots to an active LIMIT order.
     * Leaves {@link #acceptedEngineSeq()} untouched so FIFO priority survives partial fills.
     */
    public void applyFill(long deltaQty, long engineSeq, Instant timestamp) {
        if (status.isTerminal()) {
            throw new IllegalStateException("Cannot fill terminal order in status: " + status);
        }
        if (orderType != OrderType.LIMIT) {
            throw new IllegalStateException("Only active LIMIT orders accept incremental fills");
        }
        if (deltaQty <= 0) {
            throw new IllegalArgumentException("deltaQty must be > 0, got: " + deltaQty);
        }
        if (deltaQty > remainingQty) {
            throw new IllegalArgumentException(
                    "deltaQty (" + deltaQty + ") exceeds remainingQty (" + remainingQty + ")");
        }
        if (engineSeq <= 0 || engineSeq < lastEngineSeq) {
            throw new IllegalArgumentException(
                    "engineSeq (" + engineSeq + ") must be >= lastEngineSeq (" + lastEngineSeq + ")");
        }
        Objects.requireNonNull(timestamp, "timestamp must not be null");

        long newFilled = Math.addExact(filledQty, deltaQty);
        long newRemaining = Math.subtractExact(remainingQty, deltaQty);
        this.filledQty = newFilled;
        this.remainingQty = newRemaining;
        this.status = (newRemaining == 0L) ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED;
        this.lastEngineSeq = engineSeq;
        this.updatedAt = timestamp;
        verifyInvariants();
    }

    /**
     * Cancels remaining quantity on an active order, preserving any prior fills.
     * Leaves {@link #acceptedEngineSeq()} untouched.
     */
    public void cancel(CancelReason reason, long engineSeq, Instant timestamp) {
        if (status.isTerminal()) {
            throw new IllegalStateException("Cannot cancel terminal order in status: " + status);
        }
        Objects.requireNonNull(reason, "cancelReason must not be null");
        if (engineSeq <= 0 || engineSeq < lastEngineSeq) {
            throw new IllegalArgumentException(
                    "engineSeq (" + engineSeq + ") must be >= lastEngineSeq (" + lastEngineSeq + ")");
        }
        Objects.requireNonNull(timestamp, "timestamp must not be null");

        this.canceledQty = this.remainingQty;
        this.remainingQty = 0L;
        this.status = OrderStatus.CANCELED;
        this.cancelReason = reason;
        this.lastEngineSeq = engineSeq;
        this.updatedAt = timestamp;
        verifyInvariants();
    }

    private void verifyInvariants() {
        if (filledQty < 0 || remainingQty < 0 || canceledQty < 0) {
            throw new IllegalStateException("Order quantities must never be negative");
        }
        if (orderType == OrderType.LIMIT && status != OrderStatus.REJECTED && priceTicks == null) {
            throw new IllegalStateException("Accepted LIMIT order must have priceTicks");
        }
        if (orderType == OrderType.MARKET && status != OrderStatus.REJECTED && priceTicks != null) {
            throw new IllegalStateException("Accepted MARKET order must not have priceTicks");
        }
        if (orderType == OrderType.MARKET && status.isActive()) {
            throw new IllegalStateException("MARKET order must never rest in status: " + status);
        }
        if (status != OrderStatus.REJECTED) {
            if (rejectReason != null) {
                throw new IllegalStateException("Non-REJECTED order must have null rejectReason");
            }
            if (orderType == OrderType.LIMIT && timeInForce != TimeInForce.GTC) {
                throw new IllegalStateException("Accepted LIMIT order must have timeInForce=GTC");
            }
            if (orderType == OrderType.MARKET && timeInForce != TimeInForce.IOC) {
                throw new IllegalStateException("Accepted MARKET order must have timeInForce=IOC");
            }
        }
        if (status != OrderStatus.CANCELED && cancelReason != null) {
            throw new IllegalStateException("Non-CANCELED order must have null cancelReason");
        }
        switch (status) {
            case REJECTED -> {
                if (filledQty != 0 || remainingQty != 0 || canceledQty != 0) {
                    throw new IllegalStateException("REJECTED order must have filled=remaining=canceled=0");
                }
                if (acceptedEngineSeq != null) {
                    throw new IllegalStateException("REJECTED order must not have acceptedEngineSeq");
                }
                if (rejectReason == null) {
                    throw new IllegalStateException("REJECTED order must have rejectReason");
                }
            }
            case NEW -> {
                requireAcceptedSeq();
                if (filledQty != 0 || remainingQty != originalQty || canceledQty != 0) {
                    throw new IllegalStateException("NEW order violates quantity invariant");
                }
            }
            case PARTIALLY_FILLED -> {
                requireAcceptedSeq();
                if (filledQty <= 0 || remainingQty <= 0 || canceledQty != 0
                        || Math.addExact(filledQty, remainingQty) != originalQty) {
                    throw new IllegalStateException("PARTIALLY_FILLED order violates conservation invariant");
                }
            }
            case FILLED -> {
                requireAcceptedSeq();
                if (filledQty != originalQty || remainingQty != 0 || canceledQty != 0) {
                    throw new IllegalStateException("FILLED order violates conservation invariant");
                }
            }
            case CANCELED -> {
                requireAcceptedSeq();
                if (remainingQty != 0 || canceledQty <= 0
                        || Math.addExact(filledQty, canceledQty) != originalQty) {
                    throw new IllegalStateException("CANCELED order violates conservation invariant");
                }
                if (cancelReason == null) {
                    throw new IllegalStateException("CANCELED order must have cancelReason");
                }
                if (orderType == OrderType.MARKET) {
                    CancelReason expected = (filledQty == 0)
                            ? CancelReason.NO_LIQUIDITY
                            : CancelReason.UNFILLED_REMAINDER;
                    if (cancelReason != expected) {
                        throw new IllegalStateException(
                                "CANCELED MARKET order expected cancelReason=" + expected
                                        + ", got: " + cancelReason);
                    }
                }
            }
        }
    }

    private void requireAcceptedSeq() {
        if (acceptedEngineSeq == null || acceptedEngineSeq <= 0) {
            throw new IllegalStateException("Accepted order must have positive acceptedEngineSeq");
        }
        if (lastEngineSeq < acceptedEngineSeq) {
            throw new IllegalStateException(
                    "lastEngineSeq (" + lastEngineSeq + ") must be >= acceptedEngineSeq ("
                            + acceptedEngineSeq + ")");
        }
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if ("traderId".equals(field) || "clientOrderId".equals(field)) {
            OrderId.validateIdentifier(value, field);
        }
        return value;
    }

    public OrderId orderId() { return orderId; }
    public long instrumentId() { return instrumentId; }
    public String traderId() { return traderId; }
    public String clientOrderId() { return clientOrderId; }
    public String requestHash() { return requestHash; }
    public OrderSide side() { return side; }
    public OrderType orderType() { return orderType; }
    public TimeInForce timeInForce() { return timeInForce; }
    public PriceTicks priceTicks() { return priceTicks; }
    public long originalQty() { return originalQty; }
    public long filledQty() { return filledQty; }
    public long remainingQty() { return remainingQty; }
    public long canceledQty() { return canceledQty; }
    public OrderStatus status() { return status; }
    public RejectReason rejectReason() { return rejectReason; }
    public CancelReason cancelReason() { return cancelReason; }
    public Long acceptedEngineSeq() { return acceptedEngineSeq; }
    public long lastEngineSeq() { return lastEngineSeq; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
}
