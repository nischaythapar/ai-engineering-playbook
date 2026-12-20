package com.nischay.exchange.org;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for {@code organizations} (IN-101).
 */
@Repository
public class OrganizationRepository {

    private final JdbcClient jdbcClient;

    public OrganizationRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insert(Organization org) {
        Objects.requireNonNull(org, "org must not be null");
        jdbcClient.sql("""
                INSERT INTO organizations (org_id, name, org_type, active, created_at, updated_at)
                VALUES (:orgId, :name, :orgType, :active, :createdAt, :updatedAt)
                """)
                .param("orgId", org.orgId())
                .param("name", org.name())
                .param("orgType", org.orgType().name())
                .param("active", org.active())
                .param("createdAt", Timestamp.from(org.createdAt()))
                .param("updatedAt", Timestamp.from(org.updatedAt()))
                .update();
    }

    public Optional<Organization> findById(String orgId) {
        Objects.requireNonNull(orgId, "orgId must not be null");
        return jdbcClient.sql("""
                SELECT org_id, name, org_type, active, created_at, updated_at
                FROM organizations
                WHERE org_id = :orgId
                """)
                .param("orgId", orgId)
                .query(OrganizationRepository::mapRow)
                .optional();
    }

    public List<Organization> findAll() {
        return jdbcClient.sql("""
                SELECT org_id, name, org_type, active, created_at, updated_at
                FROM organizations
                ORDER BY org_id ASC
                """)
                .query(OrganizationRepository::mapRow)
                .list();
    }

    private static Organization mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Organization(
                rs.getString("org_id"),
                rs.getString("name"),
                OrganizationType.valueOf(rs.getString("org_type")),
                rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
