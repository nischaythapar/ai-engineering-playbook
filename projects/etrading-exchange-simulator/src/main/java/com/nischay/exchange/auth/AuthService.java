package com.nischay.exchange.auth;

import com.nischay.exchange.api.ApiValidationException;
import com.nischay.exchange.auth.AuthExceptions.AuthenticationFailedException;
import com.nischay.exchange.auth.AuthExceptions.SelfDisableForbiddenException;
import com.nischay.exchange.auth.AuthExceptions.UserAlreadyExistsException;
import com.nischay.exchange.auth.AuthExceptions.UserNotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core authentication, account-lockout, and admin user-management service (AUTH_DESIGN.md v1.1).
 */
@Service
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("\\A[a-z0-9._-]{3,64}\\z");
    private static final Pattern TRADER_ID_PATTERN = Pattern.compile("\\A[a-zA-Z0-9_-]{3,64}\\z");
    private static final int MIN_PASSWORD_CHARS = 12;
    private static final int MAX_PASSWORD_UTF8_BYTES = 72;

    private final AuthUserRepository userRepository;
    private final AuthAuditRepository auditRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties properties;
    private final Clock clock;
    private final LoginRateLimiter loginRateLimiter;
    private final String dummyHash;

    public AuthService(
            AuthUserRepository userRepository,
            AuthAuditRepository auditRepository,
            PasswordEncoder passwordEncoder,
            AuthProperties properties,
            Clock clock,
            LoginRateLimiter loginRateLimiter
    ) {
        this.userRepository = userRepository;
        this.auditRepository = auditRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
        this.loginRateLimiter = loginRateLimiter;
        // Precomputed at startup so unknown/disabled/locked logins pay full BCrypt cost (H3).
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public static String normalizeUsername(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static void validatePasswordPolicy(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_PASSWORD_CHARS) {
            throw new ApiValidationException(
                    "Password must be at least " + MIN_PASSWORD_CHARS + " characters long");
        }
        int utf8Bytes = rawPassword.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > MAX_PASSWORD_UTF8_BYTES) {
            throw new ApiValidationException(
                    "Password must not exceed " + MAX_PASSWORD_UTF8_BYTES + " UTF-8 bytes");
        }
    }

    /** Authenticates credentials with constant-time dummy BCrypt check and atomic lockout. */
    public AppUser authenticate(String rawUsername, String rawPassword, String correlationId) {
        String username = normalizeUsername(rawUsername);
        if (username.isEmpty() || username.length() > 64 || rawPassword == null || rawPassword.isEmpty()) {
            throw new AuthenticationFailedException();
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_UTF8_BYTES) {
            throw new AuthenticationFailedException();
        }
        return loginRateLimiter.executeWithPermit(() -> doAuthenticate(username, rawPassword, correlationId));
    }

    private AppUser doAuthenticate(String username, String rawPassword, String correlationId) {
        Instant now = Instant.now(clock);
        AppUser user = userRepository.findByUsername(username).orElse(null);

        // Always execute BCrypt match to eliminate timing side-channel (H3).
        String hashToVerify = (user != null) ? user.passwordHash() : dummyHash;
        boolean passwordMatches = passwordEncoder.matches(rawPassword, hashToVerify);

        if (user == null) {
            auditRepository.record("LOGIN_FAILURE", null, null, username, correlationId, now);
            throw new AuthenticationFailedException();
        }

        boolean isLocked = user.lockedUntil() != null && user.lockedUntil().isAfter(now);
        if (!user.enabled() || isLocked) {
            auditRepository.record("LOGIN_FAILURE", null, user.userId(), username, correlationId, now);
            throw new AuthenticationFailedException();
        }

        if (!passwordMatches) {
            Instant lockUntil = now.plus(Duration.ofMinutes(properties.lockoutMinutes()));
            boolean lockedNow = userRepository.recordLoginFailure(
                    user.userId(), properties.maxFailedLogins(), now, lockUntil);
            auditRepository.record(lockedNow ? "LOGIN_LOCKED" : "LOGIN_FAILURE",
                    null, user.userId(), username, correlationId, now);
            throw new AuthenticationFailedException();
        }

        if (!userRepository.recordLoginSuccess(user.userId(), user.passwordHash(), now)) {
            auditRepository.record("LOGIN_FAILURE", null, user.userId(), username, correlationId, now);
            throw new AuthenticationFailedException();
        }
        auditRepository.record("LOGIN_SUCCESS", user.userId(), user.userId(), username, correlationId, now);
        return user;
    }

    public List<AppUser> listUsers() {
        return userRepository.findAll();
    }

    @Transactional
    public AppUser createUser(
            UUID actorUserId,
            String rawUsername,
            String rawPassword,
            UserRole role,
            String rawTraderId,
            String correlationId,
            boolean bootstrap
    ) {
        String username = normalizeUsername(rawUsername);
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiValidationException("Username must match [a-z0-9._-]{3,64}");
        }
        validatePasswordPolicy(rawPassword);

        String traderId = null;
        if (role == UserRole.TRADER) {
            if (rawTraderId == null || !TRADER_ID_PATTERN.matcher(rawTraderId).matches()) {
                throw new ApiValidationException("traderId is required for TRADER and must match [a-zA-Z0-9_-]{3,64}");
            }
            traderId = rawTraderId;
        } else if (rawTraderId != null && !rawTraderId.isBlank()) {
            throw new ApiValidationException("traderId must be omitted for ADMIN and VIEWER roles");
        }

        Instant now = Instant.now(clock);
        AppUser user = new AppUser(
                UUID.randomUUID(),
                username,
                passwordEncoder.encode(rawPassword),
                role,
                traderId,
                true,
                0,
                null,
                now,
                now
        );
        try {
            userRepository.insert(user);
        } catch (DuplicateKeyException ex) {
            throw new UserAlreadyExistsException("Username or traderId already exists");
        }
        auditRepository.record(
                bootstrap ? "ADMIN_BOOTSTRAPPED" : "USER_CREATED",
                actorUserId, user.userId(), username, correlationId, now);
        return user;
    }

    @Transactional
    public AppUser disableUser(UUID actorUserId, UUID targetUserId, String correlationId) {
        if (actorUserId.equals(targetUserId)) {
            throw new SelfDisableForbiddenException("An admin cannot disable their own account");
        }
        AppUser target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new UserNotFoundException(targetUserId.toString()));
        if (target.role() == UserRole.ADMIN && target.enabled()) {
            List<UUID> enabledAdmins = userRepository.lockEnabledAdminIds();
            if (enabledAdmins.size() <= 1) {
                throw new SelfDisableForbiddenException("Cannot disable the last enabled ADMIN account");
            }
        }
        Instant now = Instant.now(clock);
        userRepository.setEnabled(targetUserId, false, now);
        userRepository.deleteSessionsByUserId(targetUserId);
        auditRepository.record("USER_DISABLED", actorUserId, targetUserId, target.username(), correlationId, now);
        return userRepository.findById(targetUserId).orElseThrow();
    }

    @Transactional
    public AppUser enableUser(UUID actorUserId, UUID targetUserId, String correlationId) {
        AppUser target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new UserNotFoundException(targetUserId.toString()));
        Instant now = Instant.now(clock);
        userRepository.setEnabled(targetUserId, true, now);
        auditRepository.record("USER_ENABLED", actorUserId, targetUserId, target.username(), correlationId, now);
        return userRepository.findById(targetUserId).orElseThrow();
    }

    @Transactional
    public void resetPassword(UUID actorUserId, UUID targetUserId, String newPassword, String correlationId) {
        validatePasswordPolicy(newPassword);
        AppUser target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new UserNotFoundException(targetUserId.toString()));
        Instant now = Instant.now(clock);
        userRepository.updatePassword(targetUserId, passwordEncoder.encode(newPassword), now);
        userRepository.deleteSessionsByUserId(targetUserId);
        auditRepository.record("PASSWORD_RESET", actorUserId, targetUserId, target.username(), correlationId, now);
    }

    public void recordLogout(UUID userId, String username, String correlationId) {
        auditRepository.record("LOGOUT", userId, userId, username, correlationId, Instant.now(clock));
    }

    public void recordSessionExpired(UUID userId, String username, String correlationId) {
        auditRepository.record("SESSION_EXPIRED", userId, userId, username, correlationId, Instant.now(clock));
    }
}
