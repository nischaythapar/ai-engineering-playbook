package com.nischay.exchange.persistence;

import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.PriceTicks;
import com.nischay.exchange.domain.Quantity;
import com.nischay.exchange.domain.TradeId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for {@code executions} using keyset cursor pagination.
 */
@Repository
public class ExecutionRepository {

    private final JdbcClient jdbcClient;

    public ExecutionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insertAll(List<Execution> executions) {
        Objects.requireNonNull(executions, "executions must not be null");
        for (Execution exec : executions) {
            jdbcClient.sql("""
                    INSERT INTO executions (
                        trade_id, instrument_id, engine_seq, fill_index,
                        buy_order_id, sell_order_id, taker_order_id, maker_order_id,
                        aggressor_side, price_ticks, quantity, executed_at
                    ) VALUES (
                        :tradeId, :instrumentId, :engineSeq, :fillIndex,
                        :buyOrderId, :sellOrderId, :takerOrderId, :makerOrderId,
                        :aggressorSide, :priceTicks, :quantity, :executedAt
                    )
                    """)
                    .param("tradeId", exec.tradeId().value())
                    .param("instrumentId", exec.instrumentId())
                    .param("engineSeq", exec.engineSeq())
                    .param("fillIndex", exec.fillIndex())
                    .param("buyOrderId", exec.buyOrderId().value())
                    .param("sellOrderId", exec.sellOrderId().value())
                    .param("takerOrderId", exec.takerOrderId().value())
                    .param("makerOrderId", exec.makerOrderId().value())
                    .param("aggressorSide", exec.aggressorSide().name())
                    .param("priceTicks", exec.priceTicks().value())
                    .param("quantity", exec.quantity().value())
                    .param("executedAt", Timestamp.from(exec.executedAt()))
                    .update();
        }
    }

    public List<Execution> findByOrderId(OrderId orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return jdbcClient.sql("""
                SELECT trade_id, instrument_id, engine_seq, fill_index,
                       buy_order_id, sell_order_id, taker_order_id, maker_order_id,
                       aggressor_side, price_ticks, quantity, executed_at
                FROM executions
                WHERE buy_order_id = :orderId OR sell_order_id = :orderId
                ORDER BY engine_seq ASC, fill_index ASC
                """)
                .param("orderId", orderId.value())
                .query(ExecutionRepository::mapRow)
                .list();
    }

    /**
     * Keyset cursor pagination ordered newest-first: {@code (engine_seq DESC, fill_index DESC)}.
     * Never uses {@code OFFSET}.
     */
    public List<Execution> findByInstrumentCursor(
            long instrumentId,
            Long cursorEngineSeq,
            Integer cursorFillIndex,
            int limit
    ) {
        // Allows max API page size (200) + 1 lookahead row used by ExchangeService to compute hasMore.
        if (limit < 1 || limit > 201) {
            throw new IllegalArgumentException("limit must be between 1 and 201, got: " + limit);
        }
        if (cursorEngineSeq == null || cursorFillIndex == null) {
            return jdbcClient.sql("""
                    SELECT trade_id, instrument_id, engine_seq, fill_index,
                           buy_order_id, sell_order_id, taker_order_id, maker_order_id,
                           aggressor_side, price_ticks, quantity, executed_at
                    FROM executions
                    WHERE instrument_id = :instrumentId
                    ORDER BY engine_seq DESC, fill_index DESC
                    LIMIT :limit
                    """)
                    .param("instrumentId", instrumentId)
                    .param("limit", limit)
                    .query(ExecutionRepository::mapRow)
                    .list();
        }
        return jdbcClient.sql("""
                SELECT trade_id, instrument_id, engine_seq, fill_index,
                       buy_order_id, sell_order_id, taker_order_id, maker_order_id,
                       aggressor_side, price_ticks, quantity, executed_at
                FROM executions
                WHERE instrument_id = :instrumentId
                  AND (engine_seq, fill_index) < (:cursorEngineSeq, :cursorFillIndex)
                ORDER BY engine_seq DESC, fill_index DESC
                LIMIT :limit
                """)
                .param("instrumentId", instrumentId)
                .param("cursorEngineSeq", cursorEngineSeq)
                .param("cursorFillIndex", cursorFillIndex)
                .param("limit", limit)
                .query(ExecutionRepository::mapRow)
                .list();
    }

    private static Execution mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Execution(
                TradeId.of(rs.getObject("trade_id", UUID.class)),
                rs.getLong("instrument_id"),
                rs.getLong("engine_seq"),
                rs.getInt("fill_index"),
                OrderId.of(rs.getObject("buy_order_id", UUID.class)),
                OrderId.of(rs.getObject("sell_order_id", UUID.class)),
                OrderId.of(rs.getObject("taker_order_id", UUID.class)),
                OrderId.of(rs.getObject("maker_order_id", UUID.class)),
                OrderSide.valueOf(rs.getString("aggressor_side")),
                PriceTicks.of(rs.getLong("price_ticks")),
                Quantity.of(rs.getLong("quantity")),
                rs.getTimestamp("executed_at").toInstant()
        );
    }
}
