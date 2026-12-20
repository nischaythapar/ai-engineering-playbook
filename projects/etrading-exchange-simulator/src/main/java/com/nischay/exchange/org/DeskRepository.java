package com.nischay.exchange.org;

import com.nischay.exchange.org.Desk.DeskType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for organisation-owned {@code desks} (IN-101).
 */
@Repository
public class DeskRepository {

    private final JdbcClient jdbcClient;

    public DeskRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insert(Desk desk) {
        Objects.requireNonNull(desk, "desk must not be null");
        jdbcClient.sql("""
                INSERT INTO desks (desk_id, org_id, code, name, desk_type, active, created_at, updated_at)
                VALUES (:deskId, :orgId, :code, :name, :deskType, :active, :createdAt, :updatedAt)
                """)
                .param("deskId", desk.deskId())
                .param("orgId", desk.orgId())
                .param("code", desk.code())
                .param("name", desk.name())
                .param("deskType", desk.deskType().name())
                .param("active", desk.active())
                .param("createdAt", Timestamp.from(desk.createdAt()))
                .param("updatedAt", Timestamp.from(desk.updatedAt()))
                .update();
    }

    public Optional<Desk> findByOrgAndId(String orgId, String deskId) {
        Objects.requireNonNull(orgId, "orgId must not be null");
        Objects.requireNonNull(deskId, "deskId must not be null");
        return jdbcClient.sql("""
                SELECT desk_id, org_id, code, name, desk_type, active, created_at, updated_at
                FROM desks
                WHERE org_id = :orgId AND desk_id = :deskId
                """)
                .param("orgId", orgId)
                .param("deskId", deskId)
                .query(DeskRepository::mapRow)
                .optional();
    }

    public List<Desk> findByOrgId(String orgId) {
        Objects.requireNonNull(orgId, "orgId must not be null");
        return jdbcClient.sql("""
                SELECT desk_id, org_id, code, name, desk_type, active, created_at, updated_at
                FROM desks
                WHERE org_id = :orgId
                ORDER BY desk_id ASC
                """)
                .param("orgId", orgId)
                .query(DeskRepository::mapRow)
                .list();
    }

    private static Desk mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Desk(
                rs.getString("desk_id"),
                rs.getString("org_id"),
                rs.getString("code"),
                rs.getString("name"),
                DeskType.valueOf(rs.getString("desk_type")),
                rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
