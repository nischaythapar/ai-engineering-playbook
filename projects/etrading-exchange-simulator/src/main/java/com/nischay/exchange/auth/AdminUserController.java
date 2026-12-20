package com.nischay.exchange.auth;

import com.nischay.exchange.api.ApiValidationException;
import com.nischay.exchange.observability.CorrelationIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only demo user management endpoints ({@code ROLE_ADMIN}, AUTH_DESIGN.md v1.1 §2.1). */
@RestController
@RequestMapping("/v1/admin/users")
public class AdminUserController {

    public record CreateUserRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotNull UserRole role,
            String traderId
    ) {
    }

    public record ResetPasswordRequest(
            @NotBlank @Size(min = 12, max = 72) String newPassword
    ) {
    }

    public record AdminUserDto(
            String userId,
            String username,
            String role,
            String traderId,
            boolean enabled,
            int failedLoginAttempts,
            Instant lockedUntil,
            Instant createdAt
    ) {
    }

    private final AuthService authService;

    public AdminUserController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping
    public ResponseEntity<List<AdminUserDto>> listUsers() {
        List<AdminUserDto> users = authService.listUsers().stream()
                .map(AdminUserController::toDto)
                .toList();
        return ResponseEntity.ok(users);
    }

    @PostMapping
    public ResponseEntity<AdminUserDto> createUser(
            @AuthenticationPrincipal ExchangeUserPrincipal actor,
            @Valid @RequestBody CreateUserRequest request
    ) {
        AppUser created = authService.createUser(
                actor.userId(),
                request.username(),
                request.password(),
                request.role(),
                request.traderId(),
                MDC.get(CorrelationIdFilter.MDC_KEY),
                false
        );
        return ResponseEntity.created(URI.create("/v1/admin/users/" + created.userId()))
                .body(toDto(created));
    }

    @PostMapping("/{userId}/disable")
    public ResponseEntity<AdminUserDto> disableUser(
            @AuthenticationPrincipal ExchangeUserPrincipal actor,
            @PathVariable String userId
    ) {
        AppUser updated = authService.disableUser(
                actor.userId(), parseUserId(userId), MDC.get(CorrelationIdFilter.MDC_KEY));
        return ResponseEntity.ok(toDto(updated));
    }

    @PostMapping("/{userId}/enable")
    public ResponseEntity<AdminUserDto> enableUser(
            @AuthenticationPrincipal ExchangeUserPrincipal actor,
            @PathVariable String userId
    ) {
        AppUser updated = authService.enableUser(
                actor.userId(), parseUserId(userId), MDC.get(CorrelationIdFilter.MDC_KEY));
        return ResponseEntity.ok(toDto(updated));
    }

    @PostMapping("/{userId}/reset-password")
    public ResponseEntity<Void> resetPassword(
            @AuthenticationPrincipal ExchangeUserPrincipal actor,
            @PathVariable String userId,
            @Valid @RequestBody ResetPasswordRequest request
    ) {
        authService.resetPassword(
                actor.userId(), parseUserId(userId), request.newPassword(), MDC.get(CorrelationIdFilter.MDC_KEY));
        return ResponseEntity.noContent().build();
    }

    private static UUID parseUserId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiValidationException("Path parameter 'userId' must be a valid UUID");
        }
    }

    private static AdminUserDto toDto(AppUser u) {
        return new AdminUserDto(
                u.userId().toString(),
                u.username(),
                u.role().name(),
                u.traderId(),
                u.enabled(),
                u.failedLoginAttempts(),
                u.lockedUntil(),
                u.createdAt()
        );
    }
}
