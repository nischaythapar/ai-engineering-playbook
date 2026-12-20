package com.nischay.exchange.persistence;

import com.nischay.exchange.domain.CancelReason;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.RejectReason;
import com.nischay.exchange.domain.TimeInForce;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for {@code orders}.
 *
 * <p><strong>FIFO recovery invariant (F-09):</strong> {@link #updateMutableFields(Order)}
 * never includes {@code accepted_engine_seq} in its SQL {@code SET} clause.
 */
@Repository
public class OrderRepository {

    private final JdbcClient jdbcClient;

    public OrderRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insert(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        String reasonCode = resolveReasonCode(order);
        jdbcClient.sql("""
                INSERT INTO orders (
                    order_id, instrument_id, trader_id, client_order_id, request_hash,
                    side, order_type, price_ticks, original_qty, filled_qty,
                    remaining_qty, canceled_qty, status, reason_code,
                    accepted_engine_seq, last_engine_seq, created_at, updated_at
                ) VALUES (
                    :orderId, :instrumentId, :traderId, :clientOrderId, :requestHash,
                    :side, :orderType, :priceTicks, :originalQty, :filledQty,
                    :remainingQty, :canceledQty, :status, :reasonCode,
                    :acceptedEngineSeq, :lastEngineSeq, :createdAt, :updatedAt
                )
                """)
                .param("orderId", order.orderId().value())
                .param("instrumentId", order.instrumentId())
                .param("traderId", order.traderId())
                .param("clientOrderId", order.clientOrderId())
                .param("requestHash", order.requestHash())
                .param("side", order.side().name())
                .param("orderType", order.orderType().name())
                .param("priceTicks", order.priceTicks() == null ? null : order.priceTicks().value())
                .param("originalQty", order.originalQty())
                .param("filledQty", order.filledQty())
                .param("remainingQty", order.remainingQty())
                .param("canceledQty", order.canceledQty())
                .param("status", order.status().name())
                .param("reasonCode", reasonCode)
                .param("acceptedEngineSeq", order.acceptedEngineSeq())
                .param("lastEngineSeq", order.lastEngineSeq())
                .param("createdAt", Timestamp.from(order.createdAt()))
                .param("updatedAt", Timestamp.from(order.updatedAt()))
                .update();
    }

    /**
     * Updates mutable lifecycle fields ONLY. {@code accepted_engine_seq} is intentionally
     * omitted from the {@code SET} clause to preserve strict FIFO priority across restarts.
     */
    public void updateMutableFields(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        String reasonCode = resolveReasonCode(order);
        int updated = jdbcClient.sql("""
                UPDATE orders
                SET filled_qty = :filledQty,
                    remaining_qty = :remainingQty,
                    canceled_qty = :canceledQty,
                    status = :status,
                    reason_code = :reasonCode,
                    last_engine_seq = :lastEngineSeq,
                    updated_at = :updatedAt
                WHERE order_id = :orderId
                  AND last_engine_seq < :lastEngineSeq
                """)
                .param("orderId", order.orderId().value())
                .param("filledQty", order.filledQty())
                .param("remainingQty", order.remainingQty())
                .param("canceledQty", order.canceledQty())
                .param("status", order.status().name())
                .param("reasonCode", reasonCode)
                .param("lastEngineSeq", order.lastEngineSeq())
                .param("updatedAt", Timestamp.from(order.updatedAt()))
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Expected 1 updated order row for " + order.orderId() + ", got " + updated);
        }
    }

    public Optional<Order> findById(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return jdbcClient.sql("""
                SELECT order_id, instrument_id, trader_id, client_order_id, request_hash,
                       side, order_type, price_ticks, original_qty, filled_qty,
                       remaining_qty, canceled_qty, status, reason_code,
                       accepted_engine_seq, last_engine_seq, created_at, updated_at
                FROM orders
                WHERE order_id = :orderId
                """)
                .param("orderId", orderId.value())
                .query(OrderRepository::mapRow)
                .optional();
    }

    public Optional<Order> findByTraderAndClientOrderId(String traderId, String clientOrderId) {
        Objects.requireNonNull(traderId, "traderId must not be null");
        Objects.requireNonNull(clientOrderId, "clientOrderId must not be null");
        return jdbcClient.sql("""
                SELECT order_id, instrument_id, trader_id, client_order_id, request_hash,
                       side, order_type, price_ticks, original_qty, filled_qty,
                       remaining_qty, canceled_qty, status, reason_code,
                       accepted_engine_seq, last_engine_seq, created_at, updated_at
                FROM orders
                WHERE trader_id = :traderId AND client_order_id = :clientOrderId
                """)
                .param("traderId", traderId)
                .param("clientOrderId", clientOrderId)
                .query(OrderRepository::mapRow)
                .optional();
    }

    /** Loads active resting orders in strict FIFO recovery order ({@code accepted_engine_seq ASC}). */
    public List<Order> findOpenOrdersByInstrument(long instrumentId) {
        return jdbcClient.sql("""
                SELECT order_id, instrument_id, trader_id, client_order_id, request_hash,
                       side, order_type, price_ticks, original_qty, filled_qty,
                       remaining_qty, canceled_qty, status, reason_code,
                       accepted_engine_seq, last_engine_seq, created_at, updated_at
                FROM orders
                WHERE instrument_id = :instrumentId
                  AND status IN ('NEW', 'PARTIALLY_FILLED')
                ORDER BY accepted_engine_seq ASC
                """)
                .param("instrumentId", instrumentId)
                .query(OrderRepository::mapRow)
                .list();
    }

    /**
     * Loads a trader's orders newest-first ({@code created_at DESC, order_id DESC})
     * with optional instrument filter, status filter, and keyset cursor ({@code GAP-04}).
     */
    public List<Order> findByTraderCursor(
            String traderId,
            Long instrumentId,
            List<OrderStatus> statuses,
            Instant cursorCreatedAt,
            UUID cursorOrderId,
            int limit
    ) {
        Objects.requireNonNull(traderId, "traderId must not be null");
        StringBuilder sql = new StringBuilder("""
                SELECT order_id, instrument_id, trader_id, client_order_id, request_hash,
                       side, order_type, price_ticks, original_qty, filled_qty,
                       remaining_qty, canceled_qty, status, reason_code,
                       accepted_engine_seq, last_engine_seq, created_at, updated_at
                FROM orders
                WHERE trader_id = :traderId
                """);
        if (instrumentId != null) {
            sql.append("  AND instrument_id = :instrumentId\n");
        }
        if (statuses != null && !statuses.isEmpty()) {
            sql.append("  AND status IN (:statuses)\n");
        }
        if (cursorCreatedAt != null && cursorOrderId != null) {
            sql.append("  AND (created_at, order_id) < (:cursorCreatedAt, :cursorOrderId)\n");
        }
        sql.append("ORDER BY created_at DESC, order_id DESC\nLIMIT :limit");

        var spec = jdbcClient.sql(sql.toString())
                .param("traderId", traderId)
                .param("limit", limit);
        if (instrumentId != null) {
            spec = spec.param("instrumentId", instrumentId);
        }
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.param("statuses", statuses.stream().map(Enum::name).toList());
        }
        if (cursorCreatedAt != null && cursorOrderId != null) {
            spec = spec.param("cursorCreatedAt", Timestamp.from(cursorCreatedAt))
                    .param("cursorOrderId", cursorOrderId);
        }
        return spec.query(OrderRepository::mapRow).list();
    }

    private static String resolveReasonCode(Order order) {
        if (order.rejectReason() != null) {
            return order.rejectReason().name();
        }
        if (order.cancelReason() != null) {
            return order.cancelReason().name();
        }
        return null;
    }

    private static Order mapRow(ResultSet rs, int rowNum) throws SQLException {
        OrderType orderType = OrderType.valueOf(rs.getString("order_type"));
        TimeInForce tif = (orderType == OrderType.LIMIT) ? TimeInForce.GTC : TimeInForce.IOC;
        OrderStatus status = OrderStatus.valueOf(rs.getString("status"));
        Long rawPrice = rs.getObject("price_ticks", Long.class);
        PriceTicks priceTicks = rawPrice == null ? null : PriceTicks.of(rawPrice);
        String reason = rs.getString("reason_code");
        RejectReason rejectReason = (status == OrderStatus.REJECTED && reason != null)
                ? RejectReason.valueOf(reason) : null;
        CancelReason cancelReason = (status == OrderStatus.CANCELED && reason != null)
                ? CancelReason.valueOf(reason) : null;
        Long acceptedSeq = rs.getObject("accepted_engine_seq", Long.class);

        return Order.reconstitute(
                OrderId.of(rs.getObject("order_id", UUID.class)),
                rs.getLong("instrument_id"),
                rs.getString("trader_id"),
                rs.getString("client_order_id"),
                rs.getString("request_hash").strip(),
                OrderSide.valueOf(rs.getString("side")),
                orderType,
                tif,
                priceTicks,
                rs.getLong("original_qty"),
                rs.getLong("filled_qty"),
                rs.getLong("remaining_qty"),
                rs.getLong("canceled_qty"),
                status,
                rejectReason,
                cancelReason,
                acceptedSeq,
                rs.getLong("last_engine_seq"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
