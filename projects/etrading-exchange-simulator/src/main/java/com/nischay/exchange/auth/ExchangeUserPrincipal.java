package com.nischay.exchange.auth;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Authenticated principal stored in PostgreSQL-backed Spring Session.
 *
 * <p>{@link #getUsername()} intentionally returns the immutable {@code userId.toString()} so
 * {@code SPRING_SESSION.PRINCIPAL_NAME} is never affected by username casing (H2).
 */
public final class ExchangeUserPrincipal implements UserDetails, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID userId;
    private final String displayUsername;
    private final UserRole role;
    private final String traderId;
    private final boolean enabled;

    public ExchangeUserPrincipal(UUID userId, String displayUsername, UserRole role, String traderId, boolean enabled) {
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.displayUsername = Objects.requireNonNull(displayUsername, "displayUsername must not be null");
        this.role = Objects.requireNonNull(role, "role must not be null");
        this.traderId = traderId;
        this.enabled = enabled;
    }

    public static ExchangeUserPrincipal from(AppUser user) {
        return new ExchangeUserPrincipal(
                user.userId(), user.username(), user.role(), user.traderId(), user.enabled());
    }

    public UUID userId() {
        return userId;
    }

    public String displayUsername() {
        return displayUsername;
    }

    public UserRole role() {
        return role;
    }

    public String traderId() {
        return traderId;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return userId.toString();
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
