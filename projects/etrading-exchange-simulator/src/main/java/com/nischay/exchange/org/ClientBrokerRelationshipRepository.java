package com.nischay.exchange.org;

import com.nischay.exchange.org.ClientBrokerRelationship.RelationshipStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for {@code client_broker_relationships} (IN-101).
 */
@Repository
public class ClientBrokerRelationshipRepository {

    private final JdbcClient jdbcClient;

    public ClientBrokerRelationshipRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insert(ClientBrokerRelationship relationship) {
        Objects.requireNonNull(relationship, "relationship must not be null");
        jdbcClient.sql("""
                INSERT INTO client_broker_relationships (
                    relationship_id, client_org_id, client_org_type,
                    broker_org_id, broker_org_type, status, dma_enabled, created_at, updated_at
                ) VALUES (
                    :relationshipId, :clientOrgId, 'BUY_SIDE',
                    :brokerOrgId, 'BROKER_DEALER', :status, :dmaEnabled, :createdAt, :updatedAt
                )
                """)
                .param("relationshipId", relationship.relationshipId())
                .param("clientOrgId", relationship.clientOrgId())
                .param("brokerOrgId", relationship.brokerOrgId())
                .param("status", relationship.status().name())
                .param("dmaEnabled", relationship.dmaEnabled())
                .param("createdAt", Timestamp.from(relationship.createdAt()))
                .param("updatedAt", Timestamp.from(relationship.updatedAt()))
                .update();
    }

    public Optional<ClientBrokerRelationship> findByClientAndBroker(String clientOrgId, String brokerOrgId) {
        Objects.requireNonNull(clientOrgId, "clientOrgId must not be null");
        Objects.requireNonNull(brokerOrgId, "brokerOrgId must not be null");
        return jdbcClient.sql("""
                SELECT relationship_id, client_org_id, broker_org_id, status, dma_enabled, created_at, updated_at
                FROM client_broker_relationships
                WHERE client_org_id = :clientOrgId AND broker_org_id = :brokerOrgId
                """)
                .param("clientOrgId", clientOrgId)
                .param("brokerOrgId", brokerOrgId)
                .query(ClientBrokerRelationshipRepository::mapRow)
                .optional();
    }

    public List<ClientBrokerRelationship> findByClientOrgId(String clientOrgId) {
        Objects.requireNonNull(clientOrgId, "clientOrgId must not be null");
        return jdbcClient.sql("""
                SELECT relationship_id, client_org_id, broker_org_id, status, dma_enabled, created_at, updated_at
                FROM client_broker_relationships
                WHERE client_org_id = :clientOrgId
                ORDER BY relationship_id ASC
                """)
                .param("clientOrgId", clientOrgId)
                .query(ClientBrokerRelationshipRepository::mapRow)
                .list();
    }

    public List<ClientBrokerRelationship> findByBrokerOrgId(String brokerOrgId) {
        Objects.requireNonNull(brokerOrgId, "brokerOrgId must not be null");
        return jdbcClient.sql("""
                SELECT relationship_id, client_org_id, broker_org_id, status, dma_enabled, created_at, updated_at
                FROM client_broker_relationships
                WHERE broker_org_id = :brokerOrgId
                ORDER BY relationship_id ASC
                """)
                .param("brokerOrgId", brokerOrgId)
                .query(ClientBrokerRelationshipRepository::mapRow)
                .list();
    }

    private static ClientBrokerRelationship mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ClientBrokerRelationship(
                rs.getString("relationship_id"),
                rs.getString("client_org_id"),
                rs.getString("broker_org_id"),
                RelationshipStatus.valueOf(rs.getString("status")),
                rs.getBoolean("dma_enabled"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
