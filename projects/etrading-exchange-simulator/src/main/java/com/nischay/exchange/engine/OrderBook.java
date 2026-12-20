package com.nischay.exchange.engine;

import com.nischay.exchange.domain.BookLevelSnapshot;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.PriceTicks;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Mutable single-writer limit order book for one {@link Instrument}.
 *
 * <p>Bids are sorted descending by price ticks; asks are sorted ascending.
 * Empty {@link PriceLevel} entries are removed immediately on pop/remove.
 *
 * <p><strong>Not thread-safe:</strong> confined strictly to one instrument writer thread.
 * Readers consume immutable {@link OrderBookSnapshot} instances instead.
 */
public final class OrderBook {

    private final Instrument instrument;
    private final NavigableMap<Long, PriceLevel> bids = new TreeMap<>(Comparator.reverseOrder());
    private final NavigableMap<Long, PriceLevel> asks = new TreeMap<>();
    private final Map<OrderId, Order> orderIndex = new HashMap<>();

    public OrderBook(Instrument instrument) {
        this.instrument = Objects.requireNonNull(instrument, "instrument must not be null");
    }

    public Instrument instrument() {
        return instrument;
    }

    public void addRestingOrder(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.instrumentId() != instrument.instrumentId()) {
            throw new IllegalArgumentException("Order instrumentId mismatch");
        }
        if (!order.status().isActive()) {
            throw new IllegalArgumentException("Only active orders may enter OrderBook: " + order.status());
        }
        if (order.priceTicks() == null) {
            throw new IllegalArgumentException("Resting order must have priceTicks");
        }
        if (orderIndex.containsKey(order.orderId())) {
            throw new IllegalStateException("Duplicate orderId in OrderBook: " + order.orderId());
        }
        NavigableMap<Long, PriceLevel> sideMap = sideMap(order.side());
        PriceLevel level = sideMap.computeIfAbsent(
                order.priceTicks().value(), k -> new PriceLevel(order.priceTicks()));
        level.addTail(order);
        orderIndex.put(order.orderId(), order);
    }

    /** Restores an order at its exact FIFO position in its price level (used by rollback). */
    void restoreOrderAt(Order order, int fifoIndex) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.instrumentId() != instrument.instrumentId()) {
            throw new IllegalArgumentException("Order instrumentId mismatch during restore");
        }
        if (!order.status().isActive()) {
            throw new IllegalArgumentException("Only active orders may be restored: " + order.status());
        }
        if (order.priceTicks() == null) {
            throw new IllegalArgumentException("Restored order must have priceTicks");
        }
        if (orderIndex.containsKey(order.orderId())) {
            throw new IllegalStateException("Duplicate orderId during restore: " + order.orderId());
        }
        NavigableMap<Long, PriceLevel> sideMap = sideMap(order.side());
        PriceLevel level = sideMap.computeIfAbsent(
                order.priceTicks().value(), k -> new PriceLevel(order.priceTicks()));
        level.insertAt(fifoIndex, order);
        orderIndex.put(order.orderId(), order);
    }

    /** Replaces an active order in-place at its exact FIFO slot (used by rollback). */
    void replaceActiveOrder(Order replacement) {
        Objects.requireNonNull(replacement, "replacement must not be null");
        Order existing = orderIndex.get(replacement.orderId());
        if (existing == null) {
            throw new IllegalStateException("Order not present in book for replace: " + replacement.orderId());
        }
        PriceLevel level = sideMap(existing.side()).get(existing.priceTicks().value());
        if (level == null || !level.replaceInPlace(replacement.orderId(), replacement)) {
            throw new IllegalStateException("PriceLevel out of sync for order: " + replacement.orderId());
        }
        orderIndex.put(replacement.orderId(), replacement);
    }

    public PriceLevel.RemovedOrder removeOrder(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Order existing = orderIndex.remove(orderId);
        if (existing == null) {
            return null;
        }
        NavigableMap<Long, PriceLevel> sideMap = sideMap(existing.side());
        long price = existing.priceTicks().value();
        PriceLevel level = sideMap.get(price);
        if (level == null) {
            throw new IllegalStateException("Missing PriceLevel for indexed order: " + orderId);
        }
        PriceLevel.RemovedOrder removed = level.remove(orderId);
        if (removed == null) {
            throw new IllegalStateException("Order missing from PriceLevel: " + orderId);
        }
        if (level.isEmpty()) {
            sideMap.remove(price);
        }
        return removed;
    }

    public Optional<Order> findOrder(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return Optional.ofNullable(orderIndex.get(orderId));
    }

    public boolean containsOrder(OrderId orderId) {
        return orderIndex.containsKey(Objects.requireNonNull(orderId, "orderId must not be null"));
    }

    public int totalRestingOrders() {
        return orderIndex.size();
    }

    public int bidLevelCount() {
        return bids.size();
    }

    public int askLevelCount() {
        return asks.size();
    }

    PriceLevel bestBidLevel() {
        Map.Entry<Long, PriceLevel> first = bids.firstEntry();
        return first == null ? null : first.getValue();
    }

    PriceLevel bestAskLevel() {
        Map.Entry<Long, PriceLevel> first = asks.firstEntry();
        return first == null ? null : first.getValue();
    }

    PriceLevel bestLevel(OrderSide side) {
        return side == OrderSide.BUY ? bestBidLevel() : bestAskLevel();
    }

    public PriceTicks bestBidTicks() {
        PriceLevel level = bestBidLevel();
        return level == null ? null : level.priceTicks();
    }

    public PriceTicks bestAskTicks() {
        PriceLevel level = bestAskLevel();
        return level == null ? null : level.priceTicks();
    }

    /** Removes the oldest order from the best level of {@code side}, deleting the level if empty. */
    public Order popBestOrder(OrderSide side) {
        NavigableMap<Long, PriceLevel> sideMap = sideMap(side);
        Map.Entry<Long, PriceLevel> first = sideMap.firstEntry();
        if (first == null) {
            return null;
        }
        PriceLevel level = first.getValue();
        Order popped = level.popOldest();
        if (popped != null) {
            orderIndex.remove(popped.orderId());
        }
        if (level.isEmpty()) {
            sideMap.remove(first.getKey());
        }
        return popped;
    }

    /** Records a partial fill against an active maker order already in the book. */
    public void recordMakerPartialFill(Order maker, long deltaQty) {
        PriceLevel level = sideMap(maker.side()).get(maker.priceTicks().value());
        if (level == null) {
            throw new IllegalStateException("Missing PriceLevel for maker: " + maker.orderId());
        }
        level.recordPartialFill(deltaQty);
    }

    public boolean isCrossed() {
        PriceTicks bid = bestBidTicks();
        PriceTicks ask = bestAskTicks();
        return bid != null && ask != null && bid.value() >= ask.value();
    }

    public OrderBookSnapshot snapshot(long asOfEngineSeq, int maxDepth, Instant capturedAt) {
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be >= 1, got: " + maxDepth);
        }
        Objects.requireNonNull(capturedAt, "capturedAt must not be null");
        List<BookLevelSnapshot> bidLevels = collectLevels(bids, maxDepth);
        List<BookLevelSnapshot> askLevels = collectLevels(asks, maxDepth);
        return new OrderBookSnapshot(
                instrument.symbol(),
                instrument.tickScale(),
                asOfEngineSeq,
                bestBidTicks(),
                bestAskTicks(),
                bidLevels,
                askLevels,
                capturedAt
        );
    }

    /** Returns an unmodifiable snapshot of all resting orders across both sides (for invariant checks). */
    public List<Order> allRestingOrders() {
        return List.copyOf(orderIndex.values());
    }

    /** Returns FIFO orders at a specific price level (empty if level does not exist). */
    public List<Order> ordersAt(OrderSide side, long priceTicks) {
        PriceLevel level = sideMap(side).get(priceTicks);
        return level == null ? List.of() : level.ordersInFifoOrder();
    }

    private static List<BookLevelSnapshot> collectLevels(NavigableMap<Long, PriceLevel> map, int maxDepth) {
        List<BookLevelSnapshot> result = new ArrayList<>(Math.min(map.size(), maxDepth));
        for (PriceLevel level : map.values()) {
            if (result.size() >= maxDepth) {
                break;
            }
            result.add(level.toSnapshot());
        }
        return result;
    }

    private NavigableMap<Long, PriceLevel> sideMap(OrderSide side) {
        Objects.requireNonNull(side, "side must not be null");
        return side == OrderSide.BUY ? bids : asks;
    }
}
