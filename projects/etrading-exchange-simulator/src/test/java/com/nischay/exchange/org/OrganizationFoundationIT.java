package com.nischay.exchange.org;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.org.ClientBrokerRelationship.RelationshipStatus;
import com.nischay.exchange.org.Desk.DeskType;
import com.nischay.exchange.org.TradingAccount.TradingAccountType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for IN-101 ({@code V7__create_institutional_organisation_foundation.sql})
 * against real PostgreSQL 16 (empty DB, V6 upgrade with 91 legacy orders, constraints, idempotency).
 */
@Testcontainers
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
class OrganizationFoundationIT {

    private static final String DUMMY_BCRYPT =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("exchange_sim")
            .withUsername("exchange_dev")
            .withPassword("exchange_test");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    DeskRepository deskRepository;

    @Autowired
    TradingAccountRepository tradingAccountRepository;

    @Autowired
    ClientBrokerRelationshipRepository relationshipRepository;

    @Autowired
    JdbcClient jdbcClient;

    @Test
    void emptyDbMigratesToV7WithSeededReferenceDataAndIdempotentReseed() {
        List<Organization> orgs = organizationRepository.findAll();
        assertThat(orgs).hasSize(5);
        assertThat(orgs).extracting(Organization::orgId).containsExactlyInAnyOrder(
                "ORG-AM-NORTH", "ORG-AM-CREST", "ORG-BD-APEX", "ORG-EX-CORE", "ORG-LEGACY-UNASSIGNED");

        assertThat(organizationRepository.findById("ORG-AM-NORTH").orElseThrow().orgType())
                .isEqualTo(OrganizationType.BUY_SIDE);
        assertThat(organizationRepository.findById("ORG-BD-APEX").orElseThrow().orgType())
                .isEqualTo(OrganizationType.BROKER_DEALER);
        assertThat(organizationRepository.findById("ORG-EX-CORE").orElseThrow().orgType())
                .isEqualTo(OrganizationType.EXCHANGE);
        Organization legacy = organizationRepository.findById("ORG-LEGACY-UNASSIGNED").orElseThrow();
        assertThat(legacy.orgType()).isEqualTo(OrganizationType.LEGACY);
        assertThat(legacy.active()).isFalse();

        assertThat(deskRepository.findByOrgId("ORG-AM-NORTH")).hasSize(2);
        assertThat(deskRepository.findByOrgId("ORG-AM-CREST")).hasSize(1);
        assertThat(deskRepository.findByOrgId("ORG-BD-APEX")).hasSize(2);
        assertThat(deskRepository.findByOrgId("ORG-EX-CORE")).hasSize(2);
        assertThat(deskRepository.findByOrgId("ORG-LEGACY-UNASSIGNED")).isEmpty();

        assertThat(tradingAccountRepository.findByOrgId("ORG-AM-NORTH")).hasSize(2);
        assertThat(tradingAccountRepository.findByOrgId("ORG-AM-CREST")).hasSize(1);
        assertThat(tradingAccountRepository.findByOrgId("ORG-BD-APEX")).hasSize(1);
        assertThat(tradingAccountRepository.findByOrgId("ORG-LEGACY-UNASSIGNED")).isEmpty();

        var northApex = relationshipRepository.findByClientAndBroker("ORG-AM-NORTH", "ORG-BD-APEX").orElseThrow();
        assertThat(northApex.status()).isEqualTo(RelationshipStatus.ACTIVE);
        assertThat(northApex.dmaEnabled()).isTrue();
        var crestApex = relationshipRepository.findByClientAndBroker("ORG-AM-CREST", "ORG-BD-APEX").orElseThrow();
        assertThat(crestApex.status()).isEqualTo(RelationshipStatus.ACTIVE);
        assertThat(relationshipRepository.findByBrokerOrgId("ORG-BD-APEX")).hasSize(2);

        // Idempotent re-seed creates zero duplicate rows across all 4 tables.
        jdbcClient.sql("""
                INSERT INTO organizations (org_id, name, org_type, active) VALUES
                    ('ORG-AM-NORTH', 'Northstar Asset Management', 'BUY_SIDE', TRUE),
                    ('ORG-LEGACY-UNASSIGNED', 'Legacy Unassigned', 'LEGACY', FALSE)
                ON CONFLICT (org_id) DO NOTHING
                """).update();
        jdbcClient.sql("""
                INSERT INTO desks (desk_id, org_id, code, name, desk_type, active) VALUES
                    ('DESK-NORTH-EXEC', 'ORG-AM-NORTH', 'EQ_EXEC', 'Equities Execution Desk', 'EXECUTION', TRUE)
                ON CONFLICT (desk_id) DO NOTHING
                """).update();
        jdbcClient.sql("""
                INSERT INTO trading_accounts (account_id, org_id, account_code, name, account_type, active) VALUES
                    ('ACCT-NORTH-EQ-A', 'ORG-AM-NORTH', 'FUND-EQ-A', 'Northstar US Equities Fund A', 'CLIENT_FUND', TRUE)
                ON CONFLICT (account_id) DO NOTHING
                """).update();
        jdbcClient.sql("""
                INSERT INTO client_broker_relationships (
                    relationship_id, client_org_id, client_org_type, broker_org_id, broker_org_type, status, dma_enabled
                ) VALUES ('CBR-NORTH-APEX', 'ORG-AM-NORTH', 'BUY_SIDE', 'ORG-BD-APEX', 'BROKER_DEALER', 'ACTIVE', TRUE)
                ON CONFLICT (relationship_id) DO NOTHING
                """).update();
        assertThat(organizationRepository.findAll()).hasSize(5);
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM desks").query(Integer.class).single()).isEqualTo(7);
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM trading_accounts").query(Integer.class).single()).isEqualTo(4);
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM client_broker_relationships").query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void constraintsRejectDuplicatesInvalidFksAndInvalidRelationshipTypes() {
        Instant now = Instant.now();

        // Duplicate org_id rejected.
        assertThatThrownBy(() -> organizationRepository.insert(
                new Organization("ORG-AM-NORTH", "Dup", OrganizationType.BUY_SIDE, true, now, now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Desk referencing nonexistent org rejected.
        assertThatThrownBy(() -> deskRepository.insert(
                new Desk("DESK-BAD", "ORG-DOES-NOT-EXIST", "BAD", "Bad", DeskType.EXECUTION, true, now, now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Trading account referencing nonexistent org rejected.
        assertThatThrownBy(() -> tradingAccountRepository.insert(
                new TradingAccount("ACCT-BAD", "ORG-DOES-NOT-EXIST", "BAD", "Bad", TradingAccountType.CLIENT_FUND, true, now, now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Self-referential relationship rejected directly by PostgreSQL CHECK constraint.
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO client_broker_relationships (
                    relationship_id, client_org_id, client_org_type, broker_org_id, broker_org_type, status, dma_enabled
                ) VALUES ('CBR-SELF-DB', 'ORG-AM-NORTH', 'BUY_SIDE', 'ORG-AM-NORTH', 'BROKER_DEALER', 'ACTIVE', FALSE)
                """).update())
                .isInstanceOf(DataIntegrityViolationException.class);

        // Invalid client_org_type (EXCHANGE org in client slot) rejected by composite FK.
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO client_broker_relationships (
                    relationship_id, client_org_id, client_org_type, broker_org_id, broker_org_type, status, dma_enabled
                ) VALUES ('CBR-BAD-CLIENT', 'ORG-EX-CORE', 'BUY_SIDE', 'ORG-BD-APEX', 'BROKER_DEALER', 'ACTIVE', FALSE)
                """).update())
                .isInstanceOf(DataIntegrityViolationException.class);

        // Invalid broker_org_type (BUY_SIDE org in broker slot) rejected by composite FK.
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO client_broker_relationships (
                    relationship_id, client_org_id, client_org_type, broker_org_id, broker_org_type, status, dma_enabled
                ) VALUES ('CBR-BAD-BROKER', 'ORG-AM-NORTH', 'BUY_SIDE', 'ORG-AM-CREST', 'BROKER_DEALER', 'ACTIVE', FALSE)
                """).update())
                .isInstanceOf(DataIntegrityViolationException.class);

        // app_users desk_id without org_id rejected by CHECK constraint.
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO app_users (user_id, username, password_hash, role, trader_id, org_id, desk_id)
                VALUES (:uid, 'bad-desk-user', :hash, 'VIEWER', NULL, NULL, 'DESK-NORTH-EXEC')
                """).param("uid", UUID.randomUUID()).param("hash", DUMMY_BCRYPT).update())
                .isInstanceOf(DataIntegrityViolationException.class);

        // app_users cross-organisation (org_id != desk.org_id) rejected by composite FK.
        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO app_users (user_id, username, password_hash, role, trader_id, org_id, desk_id)
                VALUES (:uid, 'cross-org-desk-user', :hash, 'VIEWER', NULL, 'ORG-AM-CREST', 'DESK-NORTH-EXEC')
                """).param("uid", UUID.randomUUID()).param("hash", DUMMY_BCRYPT).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void upgradeFromV6PreservesLegacyUsersAndAll91HistoricalOrders() {
        try (PostgreSQLContainer<?> upgradeDb = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("exchange_v6_upgrade")
                .withUsername("exchange_dev")
                .withPassword("exchange_test")) {
            upgradeDb.start();
            var ds = new DriverManagerDataSource(
                    upgradeDb.getJdbcUrl(), upgradeDb.getUsername(), upgradeDb.getPassword());
            JdbcClient client = JdbcClient.create(ds);

            // 1. Migrate strictly to V6.
            Flyway.configure()
                    .dataSource(ds)
                    .locations("classpath:db/migration")
                    .target("6")
                    .load()
                    .migrate();

            // 2. Seed legacy users & all 91 historical orders matching live DB distribution.
            UUID adminId = UUID.randomUUID();
            UUID traderId = UUID.randomUUID();
            client.sql("""
                    INSERT INTO app_users (user_id, username, password_hash, role, trader_id, enabled)
                    VALUES (:id, 'ops-admin', :hash, 'ADMIN', NULL, TRUE)
                    """).param("id", adminId).param("hash", DUMMY_BCRYPT).update();
            client.sql("""
                    INSERT INTO app_users (user_id, username, password_hash, role, trader_id, enabled)
                    VALUES (:id, 'ops-trader', :hash, 'TRADER', 'demo-trader-1', TRUE)
                    """).param("id", traderId).param("hash", DUMMY_BCRYPT).update();

            long instId = client.sql("SELECT instrument_id FROM instruments WHERE symbol = 'ACME'")
                    .query(Long.class).single();
            Map<String, Integer> dist = Map.of("demo-trader-1", 47, "trader-alpha", 42, "trader-beta", 2);
            long seq = 1L;
            for (var entry : dist.entrySet()) {
                for (int i = 0; i < entry.getValue(); i++) {
                    client.sql("""
                            INSERT INTO orders (
                                order_id, instrument_id, trader_id, client_order_id, request_hash,
                                side, order_type, price_ticks, original_qty, filled_qty,
                                remaining_qty, canceled_qty, status, accepted_engine_seq,
                                last_engine_seq, created_at, updated_at
                            ) VALUES (
                                :oid, :inst, :trader, :cid, repeat('a', 64),
                                'BUY', 'LIMIT', 10000, 10, 0, 10, 0, 'NEW', :seq, :seq, NOW(), NOW()
                            )
                            """)
                            .param("oid", UUID.randomUUID())
                            .param("inst", instId)
                            .param("trader", entry.getKey())
                            .param("cid", "legacy-" + entry.getKey() + "-" + i)
                            .param("seq", seq++)
                            .update();
                }
            }

            // 3. Apply V7 migration on top of populated V6 database.
            var result = Flyway.configure()
                    .dataSource(ds)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(result.targetSchemaVersion).isEqualTo("7");

            // 4. Verify zero auto-mapping of legacy app_users (ADR-0014).
            Integer nullOrgUsers = client.sql(
                    "SELECT COUNT(*) FROM app_users WHERE org_id IS NULL AND desk_id IS NULL")
                    .query(Integer.class).single();
            assertThat(nullOrgUsers).isEqualTo(2);

            String adminRole = client.sql("SELECT role FROM app_users WHERE username = 'ops-admin'")
                    .query(String.class).single();
            String traderKey = client.sql("SELECT trader_id FROM app_users WHERE username = 'ops-trader'")
                    .query(String.class).single();
            assertThat(adminRole).isEqualTo("ADMIN");
            assertThat(traderKey).isEqualTo("demo-trader-1");

            // 5. Verify ALL 91 historical orders preserved intact with original trader_ids.
            assertThat(client.sql("SELECT COUNT(*) FROM orders").query(Integer.class).single()).isEqualTo(91);
            assertThat(client.sql("SELECT COUNT(*) FROM orders WHERE trader_id = 'demo-trader-1'").query(Integer.class).single()).isEqualTo(47);
            assertThat(client.sql("SELECT COUNT(*) FROM orders WHERE trader_id = 'trader-alpha'").query(Integer.class).single()).isEqualTo(42);
            assertThat(client.sql("SELECT COUNT(*) FROM orders WHERE trader_id = 'trader-beta'").query(Integer.class).single()).isEqualTo(2);

            // 6. Verify institutional reference tables seeded cleanly.
            assertThat(client.sql("SELECT COUNT(*) FROM organizations").query(Integer.class).single()).isEqualTo(5);
            assertThat(client.sql("SELECT COUNT(*) FROM desks").query(Integer.class).single()).isEqualTo(7);
            assertThat(client.sql("SELECT COUNT(*) FROM trading_accounts").query(Integer.class).single()).isEqualTo(4);
            assertThat(client.sql("SELECT COUNT(*) FROM client_broker_relationships").query(Integer.class).single()).isEqualTo(2);
        }
    }
}
