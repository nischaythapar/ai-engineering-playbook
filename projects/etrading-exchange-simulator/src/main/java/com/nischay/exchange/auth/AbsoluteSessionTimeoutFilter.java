package com.nischay.exchange.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nischay.exchange.observability.CorrelationIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces the absolute session lifetime ({@code AUTH_DESIGN.md v1.1 M3}) independent of
 * Spring Session's rolling idle timeout.
 */
public class AbsoluteSessionTimeoutFilter extends OncePerRequestFilter {

    public static final String SESSION_AUTHENTICATED_AT = "authenticatedAt";

    private final AuthProperties properties;
    private final AuthService authService;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public AbsoluteSessionTimeoutFilter(
            AuthProperties properties,
            AuthService authService,
            Clock clock,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.authService = authService;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (session != null && auth != null && auth.isAuthenticated()
                && auth.getPrincipal() instanceof ExchangeUserPrincipal principal) {
            Object attr = session.getAttribute(SESSION_AUTHENTICATED_AT);
            boolean expired = !(attr instanceof Instant authenticatedAt)
                    || Duration.between(authenticatedAt, Instant.now(clock))
                            .compareTo(Duration.ofHours(properties.absoluteSessionHours())) >= 0;
            if (expired) {
                String corrId = MDC.get(CorrelationIdFilter.MDC_KEY);
                if (corrId == null) {
                    corrId = "";
                }
                authService.recordSessionExpired(principal.userId(), principal.displayUsername(), corrId);
                session.invalidate();
                SecurityContextHolder.clearContext();

                ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                        HttpStatus.UNAUTHORIZED, "Your session has expired. Please sign in again.");
                problem.setType(URI.create("urn:exchange-sim:error:AUTHENTICATION_REQUIRED"));
                problem.setTitle("Authentication Required");
                problem.setInstance(URI.create(request.getRequestURI()));
                problem.setProperty("errorCode", "AUTHENTICATION_REQUIRED");
                problem.setProperty("correlationId", corrId);
                problem.setProperty("errors", List.of());

                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                objectMapper.writeValue(response.getOutputStream(), problem);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
