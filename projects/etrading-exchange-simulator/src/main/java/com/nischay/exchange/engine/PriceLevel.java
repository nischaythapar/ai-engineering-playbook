package com.nischay.exchange.engine;

import com.nischay.exchange.domain.BookLevelSnapshot;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Quantity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Mutable single-writer FIFO queue of resting orders at one exact {@link PriceTicks} level.
 * Maintains aggregate {@code totalQty} with checked arithmetic (ADR-0001, ADR-0002).
 *
 * <p><strong>Not thread-safe:</strong> confined strictly to one instrument writer thread.
 */
public final class PriceLevel {

    private final PriceTicks priceTicks;
    private final Deque<Order> orders = new ArrayDeque<>();
    private long totalQty;

    public PriceLevel(PriceTicks priceTicks) {
        this.priceTicks = Objects.requireNonNull(priceTicks, "priceTicks must not be null");
    }

    public PriceTicks priceTicks() {
        return priceTicks;
    }

    public long totalQty() {
        return totalQty;
    }

    public int orderCount() {
        return orders.size();
    }

    public boolean isEmpty() {
        return orders.isEmpty();
    }

    public void addTail(Order order) {
        validateRestingOrder(order);
        long newTotal = Math.addExact(totalQty, order.remainingQty());
        orders.addLast(order);
        totalQty = newTotal;
    }

    /** Restores an order at its exact zero-based FIFO index (used by delta rollback). */
    public void insertAt(int index, Order order) {
        validateRestingOrder(order);
        if (index < 0 || index > orders.size()) {
            throw new IllegalArgumentException(
                    "index (" + index + ") out of bounds for size " + orders.size());
        }
        long newTotal = Math.addExact(totalQty, order.remainingQty());
        if (index == 0) {
            orders.addFirst(order);
        } else if (index == orders.size()) {
            orders.addLast(order);
        } else {
            List<Order> buffer = new ArrayList<>(orders.size() + 1);
            buffer.addAll(orders);
            buffer.add(index, order);
            orders.clear();
            orders.addAll(buffer);
        }
        totalQty = newTotal;
    }

    public Order peekOldest() {
        return orders.peekFirst();
    }

    public Order popOldest() {
        Order removed = orders.pollFirst();
        if (removed != null) {
            long newTotal = Math.subtractExact(totalQty, removed.remainingQty());
            if (newTotal < 0) {
                throw new IllegalStateException("PriceLevel totalQty would become negative: " + newTotal);
            }
            totalQty = newTotal;
        }
        return removed;
    }

    /**
     * Decrements aggregate level quantity when the oldest resting order is partially filled.
     * Must be called with the exact filled delta.
     */
    public void recordPartialFill(long deltaQty) {
        if (deltaQty <= 0 || deltaQty > totalQty) {
            throw new IllegalArgumentException(
                    "deltaQty (" + deltaQty + ") must be between 1 and totalQty (" + totalQty + ")");
        }
        totalQty = Math.subtractExact(totalQty, deltaQty);
    }

    /**
     * Replaces an active order in-place (preserving exact FIFO slot) during delta rollback.
     * Adjusts {@code totalQty} by the difference between new and old remaining quantities.
     */
    public boolean replaceInPlace(OrderId orderId, Order replacement) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        validateRestingOrder(replacement);
        List<Order> buffer = new ArrayList<>(orders.size());
        boolean replaced = false;
        long oldRemaining = 0L;
        for (Order current : orders) {
            if (current.orderId().equals(orderId)) {
                oldRemaining = current.remainingQty();
                buffer.add(replacement);
                replaced = true;
            } else {
                buffer.add(current);
            }
        }
        if (!replaced) {
            return false;
        }
        long delta = Math.subtractExact(replacement.remainingQty(), oldRemaining);
        long newTotal = Math.addExact(totalQty, delta);
        orders.clear();
        orders.addAll(buffer);
        totalQty = newTotal;
        return true;
    }

    /**
     * Removes an order by {@link OrderId}, returning its prior FIFO index or {@code -1} if absent.
     */
    public RemovedOrder remove(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        int idx = 0;
        Iterator<Order> it = orders.iterator();
        while (it.hasNext()) {
            Order current = it.next();
            if (current.orderId().equals(orderId)) {
                it.remove();
                totalQty = Math.subtractExact(totalQty, current.remainingQty());
                return new RemovedOrder(current, idx);
            }
            idx++;
        }
        return null;
    }

    public BookLevelSnapshot toSnapshot() {
        if (orders.isEmpty()) {
            throw new IllegalStateException("Cannot snapshot an empty PriceLevel");
        }
        return new BookLevelSnapshot(priceTicks, Quantity.of(totalQty), orders.size());
    }

    /** Returns an unmodifiable copy of current resting orders in FIFO order (for diagnostics/tests). */
    public List<Order> ordersInFifoOrder() {
        return List.copyOf(orders);
    }

    private void validateRestingOrder(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        if (!order.status().isActive()) {
            throw new IllegalArgumentException("Only active orders may rest in PriceLevel: " + order.status());
        }
        if (!priceTicks.equals(order.priceTicks())) {
            throw new IllegalArgumentException(
                    "Order priceTicks (" + order.priceTicks() + ") != level priceTicks (" + priceTicks + ")");
        }
    }

    public record RemovedOrder(Order order, int fifoIndex) {
    }
}
