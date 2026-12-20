package com.nischay.exchange.auth;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nischay.exchange.api.ApiValidationException;
import com.nischay.exchange.auth.AuthExceptions.AuthenticationFailedException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {

    @Test
    void alwaysInvokesPasswordEncoderForUnknownDisabledAndLockedUsers() {
        AuthUserRepository userRepo = mock(AuthUserRepository.class);
        AuthAuditRepository auditRepo = mock(AuthAuditRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("$2a$10$dummyhashvalue123456789012345678901234567890123456789");
        when(encoder.matches(anyString(), anyString())).thenReturn(false);

        Instant now = Instant.parse("2026-12-20T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AuthProperties props = new AuthProperties(10, 5, 15, 8, false, "", "");
        AuthService service = new AuthService(userRepo, auditRepo, encoder, props, clock, new LoginRateLimiter());

        // Unknown user
        when(userRepo.findByUsername("nobody")).thenReturn(Optional.empty());
        assertThrows(AuthenticationFailedException.class, () -> service.authenticate("nobody", "WrongPass123!", "c1"));

        // Disabled user
        AppUser disabled = new AppUser(UUID.randomUUID(), "disabled", "$2a$10$realhash", UserRole.TRADER, "tr-1",
                false, 0, null, now, now);
        when(userRepo.findByUsername("disabled")).thenReturn(Optional.of(disabled));
        assertThrows(AuthenticationFailedException.class, () -> service.authenticate("disabled", "WrongPass123!", "c2"));

        // Locked user
        AppUser locked = new AppUser(UUID.randomUUID(), "locked", "$2a$10$realhash", UserRole.TRADER, "tr-2",
                true, 5, now.plusSeconds(600), now, now);
        when(userRepo.findByUsername("locked")).thenReturn(Optional.of(locked));
        assertThrows(AuthenticationFailedException.class, () -> service.authenticate("locked", "WrongPass123!", "c3"));

        verify(encoder, times(3)).matches(anyString(), anyString());
    }

    @Test
    void enforcesMinCharsAndMax72Utf8Bytes() {
        assertThrows(ApiValidationException.class, () -> AuthService.validatePasswordPolicy("short123"));
        assertThrows(ApiValidationException.class, () -> AuthService.validatePasswordPolicy("a".repeat(73)));
        AuthService.validatePasswordPolicy("ValidPass!234");
    }

    @Test
    void bootstrapAdminRespectsEnvVarsAndEmptyTableGuard() {
        AuthUserRepository userRepo = mock(AuthUserRepository.class);
        AuthService authService = mock(AuthService.class);

        when(userRepo.countUsers()).thenReturn(0L);
        BootstrapAdminInitializer noEnv = new BootstrapAdminInitializer(
                userRepo, authService, new AuthProperties(10, 5, 15, 8, false, "", ""));
        noEnv.run(new DefaultApplicationArguments());
        verify(authService, never()).createUser(null, "", "", UserRole.ADMIN, null, "bootstrap", true);

        when(userRepo.countUsers()).thenReturn(1L);
        BootstrapAdminInitializer nonEmpty = new BootstrapAdminInitializer(
                userRepo, authService, new AuthProperties(10, 5, 15, 8, false, "ops-admin", "StrongPassword123!"));
        nonEmpty.run(new DefaultApplicationArguments());
        verify(authService, never()).createUser(null, "ops-admin", "StrongPassword123!", UserRole.ADMIN, null, "bootstrap", true);
    }

    @Test
    void rejectsLoginWhenConcurrentDisableOrResetInvalidatesGuardUpdate() {
        AuthUserRepository userRepo = mock(AuthUserRepository.class);
        AuthAuditRepository auditRepo = mock(AuthAuditRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("$2a$10$dummyhashvalue123456789012345678901234567890123456789");
        when(encoder.matches("CorrectPass123!", "$2a$10$realhash")).thenReturn(true);

        Instant now = Instant.parse("2026-12-20T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AuthProperties props = new AuthProperties(10, 5, 15, 8, false, "", "");
        AuthService service = new AuthService(userRepo, auditRepo, encoder, props, clock, new LoginRateLimiter());

        UUID uid = UUID.randomUUID();
        AppUser active = new AppUser(uid, "racer", "$2a$10$realhash", UserRole.TRADER, "tr-race",
                true, 0, null, now, now);
        when(userRepo.findByUsername("racer")).thenReturn(Optional.of(active));
        // Simulate concurrent disable/reset causing the conditional UPDATE to affect 0 rows.
        when(userRepo.recordLoginSuccess(uid, "$2a$10$realhash", now)).thenReturn(false);

        assertThrows(AuthenticationFailedException.class, () -> service.authenticate("racer", "CorrectPass123!", "c-race"));
        verify(auditRepo).record("LOGIN_FAILURE", null, uid, "racer", "c-race", now);
        verify(auditRepo, never()).record("LOGIN_SUCCESS", uid, uid, "racer", "c-race", now);
    }
}
