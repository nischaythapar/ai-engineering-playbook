package com.nischay.exchange.persistence;

import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.InstrumentStatus;
import com.nischay.exchange.domain.Symbol;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for {@code instruments} and per-instrument sequence watermarks.
 */
@Repository
public class InstrumentRepository {

    public record InstrumentState(Instrument instrument, long lastEngineSeq) {
    }

    private final JdbcClient jdbcClient;

    public InstrumentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public List<InstrumentState> findAll() {
        return jdbcClient.sql("""
                SELECT instrument_id, symbol, name, tick_scale, tick_size_ticks, lot_size,
                       min_price_ticks, max_price_ticks, min_quantity, max_quantity,
                       status, last_engine_seq
                FROM instruments
                ORDER BY instrument_id ASC
                """)
                .query(InstrumentRepository::mapRow)
                .list();
    }

    public Optional<InstrumentState> findBySymbol(Symbol symbol) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        return jdbcClient.sql("""
                SELECT instrument_id, symbol, name, tick_scale, tick_size_ticks, lot_size,
                       min_price_ticks, max_price_ticks, min_quantity, max_quantity,
                       status, last_engine_seq
                FROM instruments
                WHERE symbol = :symbol
                """)
                .param("symbol", symbol.value())
                .query(InstrumentRepository::mapRow)
                .optional();
    }

    public Optional<InstrumentState> findById(long instrumentId) {
        return jdbcClient.sql("""
                SELECT instrument_id, symbol, name, tick_scale, tick_size_ticks, lot_size,
                       min_price_ticks, max_price_ticks, min_quantity, max_quantity,
                       status, last_engine_seq
                FROM instruments
                WHERE instrument_id = :instrumentId
                """)
                .param("instrumentId", instrumentId)
                .query(InstrumentRepository::mapRow)
                .optional();
    }

    public void updateLastEngineSeq(long instrumentId, long lastEngineSeq, Instant updatedAt) {
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        int updated = jdbcClient.sql("""
                UPDATE instruments
                SET last_engine_seq = :lastEngineSeq,
                    updated_at = :updatedAt
                WHERE instrument_id = :instrumentId
                  AND last_engine_seq < :lastEngineSeq
                """)
                .param("instrumentId", instrumentId)
                .param("lastEngineSeq", lastEngineSeq)
                .param("updatedAt", Timestamp.from(updatedAt))
                .update();
        if (updated != 1) {
            throw new IllegalStateException(
                    "Failed to advance last_engine_seq to " + lastEngineSeq + " for instrument " + instrumentId);
        }
    }

    private static InstrumentState mapRow(ResultSet rs, int rowNum) throws SQLException {
        Instrument instrument = new Instrument(
                rs.getLong("instrument_id"),
                Symbol.of(rs.getString("symbol")),
                rs.getString("name"),
                rs.getInt("tick_scale"),
                rs.getLong("tick_size_ticks"),
                rs.getLong("lot_size"),
                rs.getLong("min_price_ticks"),
                rs.getLong("max_price_ticks"),
                rs.getLong("min_quantity"),
                rs.getLong("max_quantity"),
                InstrumentStatus.valueOf(rs.getString("status"))
        );
        return new InstrumentState(instrument, rs.getLong("last_engine_seq"));
    }
}
