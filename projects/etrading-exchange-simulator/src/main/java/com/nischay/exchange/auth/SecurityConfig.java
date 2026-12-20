package com.nischay.exchange.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nischay.exchange.observability.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;

/**
 * Spring Security configuration enforcing PostgreSQL-backed sessions, SPA CSRF,
 * deny-by-default RBAC, and RFC 9457 error responses (AUTH_DESIGN.md v1.1).
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder(AuthProperties properties) {
        return new BCryptPasswordEncoder(properties.bcryptStrength());
    }

    /** Prevents Spring Boot from auto-generating an unused in-memory default password. */
    @Bean
    UserDetailsService userDetailsService(AuthUserRepository userRepository) {
        return username -> userRepository.findByUsername(AuthService.normalizeUsername(username))
                .map(ExchangeUserPrincipal::from)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthProperties properties,
            AuthService authService,
            Clock clock,
            ObjectMapper objectMapper
    ) throws Exception {
        CookieCsrfTokenRepository csrfRepo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepo.setCookieCustomizer(cookie -> cookie
                .secure(properties.cookieSecure())
                .sameSite("Lax")
                .path("/"));

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepo)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fix -> fix.changeSessionId()))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/v1/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .requestMatchers("/v1/auth/me", "/v1/auth/logout").authenticated()
                        .requestMatchers("/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/v1/orders", "/v1/orders/**").hasRole("TRADER")
                        .requestMatchers(HttpMethod.GET, "/v1/instruments", "/v1/instruments/**").authenticated()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> writeProblem(
                                req, res, objectMapper, HttpStatus.UNAUTHORIZED,
                                "Authentication Required",
                                "Authentication is required to access this resource",
                                "AUTHENTICATION_REQUIRED"))
                        .accessDeniedHandler((req, res, e) -> handleAccessDenied(req, res, objectMapper, e)))
                .addFilterAfter(
                        new AbsoluteSessionTimeoutFilter(properties, authService, clock, objectMapper),
                        UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private static void handleAccessDenied(
            HttpServletRequest req,
            HttpServletResponse res,
            ObjectMapper objectMapper,
            AccessDeniedException ex
    ) throws IOException {
        if (ex instanceof CsrfException) {
            writeProblem(req, res, objectMapper, HttpStatus.FORBIDDEN,
                    "Invalid CSRF Token",
                    "Missing or invalid X-XSRF-TOKEN header",
                    "CSRF_INVALID");
        } else {
            writeProblem(req, res, objectMapper, HttpStatus.FORBIDDEN,
                    "Access Denied",
                    "You do not have permission to perform this action",
                    "ACCESS_DENIED");
        }
    }

    private static void writeProblem(
            HttpServletRequest req,
            HttpServletResponse res,
            ObjectMapper objectMapper,
            HttpStatus status,
            String title,
            String detail,
            String errorCode
    ) throws IOException {
        String corrId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (corrId == null) {
            corrId = "";
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:exchange-sim:error:" + errorCode));
        problem.setTitle(title);
        problem.setInstance(URI.create(req.getRequestURI()));
        problem.setProperty("errorCode", errorCode);
        problem.setProperty("correlationId", corrId);
        problem.setProperty("errors", List.of());

        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(res.getOutputStream(), problem);
    }
}
