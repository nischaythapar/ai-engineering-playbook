package com.nischay.exchange.auth;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Explicit Spring JDBC repository for {@code app_users} and Spring Session revocation. */
@Repository
public class AuthUserRepository {

    private final JdbcClient jdbcClient;

    public AuthUserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public long countUsers() {
        return jdbcClient.sql("SELECT COUNT(*) FROM app_users").query(Long.class).single();
    }

    public List<AppUser> findAll() {
        return jdbcClient.sql("""
                SELECT user_id, username, password_hash, role, trader_id, enabled,
                       failed_login_attempts, locked_until, created_at, updated_at
                FROM app_users
                ORDER BY created_at ASC, username ASC
                """)
                .query(AuthUserRepository::mapRow)
                .list();
    }

    public Optional<AppUser> findById(UUID userId) {
        return jdbcClient.sql("""
                SELECT user_id, username, password_hash, role, trader_id, enabled,
                       failed_login_attempts, locked_until, created_at, updated_at
                FROM app_users
                WHERE user_id = :userId
                """)
                .param("userId", userId)
                .query(AuthUserRepository::mapRow)
                .optional();
    }

    public Optional<AppUser> findByUsername(String normalizedUsername) {
        return jdbcClient.sql("""
                SELECT user_id, username, password_hash, role, trader_id, enabled,
                       failed_login_attempts, locked_until, created_at, updated_at
                FROM app_users
                WHERE LOWER(username) = :username
                """)
                .param("username", normalizedUsername)
                .query(AuthUserRepository::mapRow)
                .optional();
    }

    public List<UUID> lockEnabledAdminIds() {
        return jdbcClient.sql("""
                SELECT user_id FROM app_users
                WHERE role = 'ADMIN' AND enabled = TRUE
                FOR UPDATE
                """)
                .query(UUID.class)
                .list();
    }

    public void insert(AppUser user) {
        jdbcClient.sql("""
                INSERT INTO app_users (
                    user_id, username, password_hash, role, trader_id, enabled,
                    failed_login_attempts, locked_until, created_at, updated_at
                ) VALUES (
                    :userId, :username, :passwordHash, :role, :traderId, :enabled,
                    :failedLoginAttempts, :lockedUntil, :createdAt, :updatedAt
                )
                """)
                .param("userId", user.userId())
                .param("username", user.username())
                .param("passwordHash", user.passwordHash())
                .param("role", user.role().name())
                .param("traderId", user.traderId())
                .param("enabled", user.enabled())
                .param("failedLoginAttempts", user.failedLoginAttempts())
                .param("lockedUntil", user.lockedUntil() == null ? null : Timestamp.from(user.lockedUntil()))
                .param("createdAt", Timestamp.from(user.createdAt()))
                .param("updatedAt", Timestamp.from(user.updatedAt()))
                .update();
    }

    /** Atomic failed-login increment; resets expired lockouts first and never extends active locks (H4, M5). */
    public boolean recordLoginFailure(UUID userId, int maxAttempts, Instant now, Instant lockUntilIfTriggered) {
        int rows = jdbcClient.sql("""
                UPDATE app_users
                SET failed_login_attempts = CASE
                        WHEN locked_until IS NOT NULL AND locked_until <= :now THEN 1
                        ELSE failed_login_attempts + 1
                    END,
                    locked_until = CASE
                        WHEN locked_until IS NOT NULL AND locked_until > :now THEN locked_until
                        WHEN (CASE WHEN locked_until IS NOT NULL AND locked_until <= :now THEN 1 ELSE failed_login_attempts + 1 END) >= :maxAttempts
                            THEN :lockUntil
                        ELSE NULL
                    END,
                    updated_at = :now
                WHERE user_id = :userId
                  AND (locked_until IS NULL OR locked_until <= :now)
                """)
                .param("userId", userId)
                .param("now", Timestamp.from(now))
                .param("maxAttempts", maxAttempts)
                .param("lockUntil", Timestamp.from(lockUntilIfTriggered))
                .update();
        if (rows == 0) {
            return false;
        }
        return jdbcClient.sql("SELECT locked_until IS NOT NULL AND locked_until > :now FROM app_users WHERE user_id = :userId")
                .param("userId", userId)
                .param("now", Timestamp.from(now))
                .query(Boolean.class)
                .single();
    }

    /**
     * Resets failure counters ONLY if the account is still enabled and still carries the exact
     * BCrypt hash verified before any concurrent {@code disableUser}/{@code resetPassword} (Phase 0 High #1).
     */
    public boolean recordLoginSuccess(UUID userId, String expectedPasswordHash, Instant now) {
        int updated = jdbcClient.sql("""
                UPDATE app_users
                SET failed_login_attempts = 0,
                    locked_until = NULL,
                    updated_at = :now
                WHERE user_id = :userId
                  AND enabled = TRUE
                  AND password_hash = :expectedHash
                  AND (locked_until IS NULL OR locked_until <= :now)
                """)
                .param("userId", userId)
                .param("expectedHash", expectedPasswordHash)
                .param("now", Timestamp.from(now))
                .update();
        return updated == 1;
    }

    public void setEnabled(UUID userId, boolean enabled, Instant now) {
        jdbcClient.sql("""
                UPDATE app_users
                SET enabled = :enabled,
                    failed_login_attempts = CASE WHEN :enabled THEN 0 ELSE failed_login_attempts END,
                    locked_until = CASE WHEN :enabled THEN NULL ELSE locked_until END,
                    updated_at = :now
                WHERE user_id = :userId
                """)
                .param("userId", userId)
                .param("enabled", enabled)
                .param("now", Timestamp.from(now))
                .update();
    }

    public void updatePassword(UUID userId, String passwordHash, Instant now) {
        jdbcClient.sql("""
                UPDATE app_users
                SET password_hash = :passwordHash,
                    failed_login_attempts = 0,
                    locked_until = NULL,
                    updated_at = :now
                WHERE user_id = :userId
                """)
                .param("userId", userId)
                .param("passwordHash", passwordHash)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** Immediately revokes every server-side Spring Session row for the given userId (H2). */
    public int deleteSessionsByUserId(UUID userId) {
        return jdbcClient.sql("DELETE FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :principalName")
                .param("principalName", userId.toString())
                .update();
    }

    private static AppUser mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp lockedTs = rs.getTimestamp("locked_until");
        return new AppUser(
                rs.getObject("user_id", UUID.class),
                rs.getString("username"),
                rs.getString("password_hash"),
                UserRole.valueOf(rs.getString("role")),
                rs.getString("trader_id"),
                rs.getBoolean("enabled"),
                rs.getInt("failed_login_attempts"),
                lockedTs == null ? null : lockedTs.toInstant(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
