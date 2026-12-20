package com.nischay.exchange.org;

import com.nischay.exchange.org.TradingAccount.TradingAccountType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit Spring JDBC repository for organisation-owned {@code trading_accounts} (IN-101).
 */
@Repository
public class TradingAccountRepository {

    private final JdbcClient jdbcClient;

    public TradingAccountRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void insert(TradingAccount account) {
        Objects.requireNonNull(account, "account must not be null");
        jdbcClient.sql("""
                INSERT INTO trading_accounts (
                    account_id, org_id, account_code, name, account_type, active, created_at, updated_at
                ) VALUES (
                    :accountId, :orgId, :accountCode, :name, :accountType, :active, :createdAt, :updatedAt
                )
                """)
                .param("accountId", account.accountId())
                .param("orgId", account.orgId())
                .param("accountCode", account.accountCode())
                .param("name", account.name())
                .param("accountType", account.accountType().name())
                .param("active", account.active())
                .param("createdAt", Timestamp.from(account.createdAt()))
                .param("updatedAt", Timestamp.from(account.updatedAt()))
                .update();
    }

    public Optional<TradingAccount> findByOrgAndId(String orgId, String accountId) {
        Objects.requireNonNull(orgId, "orgId must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        return jdbcClient.sql("""
                SELECT account_id, org_id, account_code, name, account_type, active, created_at, updated_at
                FROM trading_accounts
                WHERE org_id = :orgId AND account_id = :accountId
                """)
                .param("orgId", orgId)
                .param("accountId", accountId)
                .query(TradingAccountRepository::mapRow)
                .optional();
    }

    public List<TradingAccount> findByOrgId(String orgId) {
        Objects.requireNonNull(orgId, "orgId must not be null");
        return jdbcClient.sql("""
                SELECT account_id, org_id, account_code, name, account_type, active, created_at, updated_at
                FROM trading_accounts
                WHERE org_id = :orgId
                ORDER BY account_id ASC
                """)
                .param("orgId", orgId)
                .query(TradingAccountRepository::mapRow)
                .list();
    }

    private static TradingAccount mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new TradingAccount(
                rs.getString("account_id"),
                rs.getString("org_id"),
                rs.getString("account_code"),
                rs.getString("name"),
                TradingAccountType.valueOf(rs.getString("account_type")),
                rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
