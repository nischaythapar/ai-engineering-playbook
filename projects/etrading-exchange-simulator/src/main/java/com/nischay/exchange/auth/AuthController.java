package com.nischay.exchange.auth;

import com.nischay.exchange.observability.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authentication endpoints ({@code API_SPEC.md v1.3 §2}). */
@RestController
@RequestMapping("/v1/auth")
public class AuthController {

    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 72) String password
    ) {
    }

    public record AuthUserResponse(
            String userId,
            String username,
            String role,
            String traderId
    ) {
    }

    private final AuthService authService;
    private final Clock clock;
    private final HttpSessionSecurityContextRepository contextRepository =
            new HttpSessionSecurityContextRepository();

    public AuthController(AuthService authService, Clock clock) {
        this.authService = authService;
        this.clock = clock;
    }

    /** Eagerly resolves CSRF token so Spring Security 6.3 emits {@code XSRF-TOKEN} on cold load (H1). */
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(CsrfToken csrfToken) {
        csrfToken.getToken();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/login")
    public ResponseEntity<AuthUserResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String corrId = MDC.get(CorrelationIdFilter.MDC_KEY);
        AppUser user = authService.authenticate(request.username(), request.password(), corrId);

        // Rotate / replace any pre-existing session cleanly (L6 + session fixation defense).
        HttpSession oldSession = httpRequest.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        HttpSession newSession = httpRequest.getSession(true);

        ExchangeUserPrincipal principal = ExchangeUserPrincipal.from(user);
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, httpRequest, httpResponse);
        newSession.setAttribute(AbsoluteSessionTimeoutFilter.SESSION_AUTHENTICATED_AT, Instant.now(clock));

        return ResponseEntity.ok(toResponse(principal));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @AuthenticationPrincipal ExchangeUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        String corrId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (principal != null) {
            authService.recordLogout(principal.userId(), principal.displayUsername(), corrId);
        }
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<AuthUserResponse> me(@AuthenticationPrincipal ExchangeUserPrincipal principal) {
        return ResponseEntity.ok(toResponse(principal));
    }

    private static AuthUserResponse toResponse(ExchangeUserPrincipal p) {
        return new AuthUserResponse(p.userId().toString(), p.displayUsername(), p.role().name(), p.traderId());
    }
}
