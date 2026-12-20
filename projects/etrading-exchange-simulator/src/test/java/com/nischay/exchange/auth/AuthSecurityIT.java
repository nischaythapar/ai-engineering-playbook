package com.nischay.exchange.auth;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * End-to-end PostgreSQL 16 authentication, Spring Session JDBC, CSRF, RBAC, lockout,
 * revocation, and anti-spoofing integration tests (AUTH_DESIGN.md v1.1 §5).
 */
@SpringBootTest(properties = {
        "exchange.auth.bcrypt-strength=10",
        "exchange.auth.bootstrap-admin-username=ops-bootstrap",
        "exchange.auth.bootstrap-admin-password=BootstrapAdminPass123!"
})
@AutoConfigureMockMvc
@Testcontainers
class AuthSecurityIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("exchange_sim")
            .withUsername("exchange_test")
            .withPassword("exchange_test_pw");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    private record SessionHandle(Cookie sessionCookie, Cookie xsrfCookie, String xsrfToken) {
    }

    private Cookie fetchCsrfCookie() throws Exception {
        MvcResult res = mockMvc.perform(get("/v1/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie xsrf = res.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrf, "Cold-load GET /v1/auth/csrf must emit XSRF-TOKEN cookie (H1)");
        return xsrf;
    }

    private SessionHandle loginAs(String username, String password) throws Exception {
        Cookie xsrf = fetchCsrfCookie();
        MvcResult res = mockMvc.perform(post("/v1/auth/login")
                        .cookie(xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        Cookie sid = res.getResponse().getCookie("EXCHANGE_SID");
        assertNotNull(sid, "Login must set EXCHANGE_SID cookie");
        assertTrue(sid.isHttpOnly(), "EXCHANGE_SID must be HttpOnly");
        // Refresh CSRF token after login session rotation (M1).
        MvcResult csrfRes = mockMvc.perform(get("/v1/auth/csrf").cookie(sid))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie freshXsrf = csrfRes.getResponse().getCookie("XSRF-TOKEN");
        if (freshXsrf == null) {
            freshXsrf = xsrf;
        }
        return new SessionHandle(sid, freshXsrf, freshXsrf.getValue());
    }

    @Test
    void fullAuthRbacCsrfSpoofingLockoutRevocationAndTimeoutLifecycle() throws Exception {
        // 1. Unauthenticated requests blocked with 401 + X-Correlation-Id
        mockMvc.perform(get("/v1/instruments").header("X-Correlation-Id", "unauth-inst"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-Id", "unauth-inst"))
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.correlationId").value("unauth-inst"));
        mockMvc.perform(get("/v1/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(get("/v1/admin/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        // 2. Boundary oversized inputs never 500
        Cookie xsrfInit = fetchCsrfCookie();
        mockMvc.perform(post("/v1/auth/login")
                        .cookie(xsrfInit)
                        .header("X-XSRF-TOKEN", xsrfInit.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted("u".repeat(80), "p".repeat(80))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 3. Admin logs in (mixed-case username normalization check H2)
        SessionHandle admin = loginAs("OPS-BOOTSTRAP", "BootstrapAdminPass123!");
        MvcResult meRes = mockMvc.perform(get("/v1/auth/me").cookie(admin.sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("ops-bootstrap"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();
        String adminId = objectMapper.readTree(meRes.getResponse().getContentAsString()).get("userId").asText();

        // Admin cannot disable self (409 SELF_DISABLE_FORBIDDEN)
        mockMvc.perform(post("/v1/admin/users/" + adminId + "/disable")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("SELF_DISABLE_FORBIDDEN"));

        // Admin cannot trade (strict role separation)
        mockMvc.perform(post("/v1/orders")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"adm-ord","symbol":"ACME","side":"BUY","orderType":"LIMIT","priceTicks":10000,"quantity":10}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Create TRADER alpha, TRADER beta, VIEWER
        MvcResult alphaCreated = mockMvc.perform(post("/v1/admin/users")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alpha-user","password":"AlphaPassword123!","role":"TRADER","traderId":"sec-alpha"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(content().string(not(containsString("$2"))))
                .andReturn();
        String alphaUserId = objectMapper.readTree(alphaCreated.getResponse().getContentAsString()).get("userId").asText();

        mockMvc.perform(post("/v1/admin/users")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"beta-user","password":"BetaPassword123!","role":"TRADER","traderId":"sec-beta"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/admin/users")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"viewer-user","password":"ViewerPassword123!","role":"VIEWER"}
                                """))
                .andExpect(status().isCreated());

        // GET /v1/admin/users never exposes password hashes
        mockMvc.perform(get("/v1/admin/users").cookie(admin.sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andExpect(content().string(not(containsString("$2"))));

        // 4. VIEWER RBAC: can read instruments, 403 on orders & admin
        SessionHandle viewer = loginAs("viewer-user", "ViewerPassword123!");
        mockMvc.perform(get("/v1/instruments").cookie(viewer.sessionCookie()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v1/orders").cookie(viewer.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
        mockMvc.perform(get("/v1/admin/users").cookie(viewer.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // 5. CSRF required on mutating requests (403 CSRF_INVALID)
        SessionHandle alpha = loginAs("alpha-user", "AlphaPassword123!");
        mockMvc.perform(post("/v1/orders")
                        .cookie(alpha.sessionCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"no-csrf","symbol":"ACME","side":"BUY","orderType":"LIMIT","priceTicks":10000,"quantity":10}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_INVALID"));

        // 6. Spoofed X-Trader-Id header ignored — order belongs strictly to sec-alpha
        MvcResult alphaOrd = mockMvc.perform(post("/v1/orders")
                        .cookie(alpha.sessionCookie(), alpha.xsrfCookie())
                        .header("X-XSRF-TOKEN", alpha.xsrfToken())
                        .header("X-Trader-Id", "sec-beta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"spoof-1","symbol":"ACME","side":"BUY","orderType":"LIMIT","priceTicks":10000,"quantity":10}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.traderId").value("sec-alpha"))
                .andReturn();
        String alphaOrderId = objectMapper.readTree(alphaOrd.getResponse().getContentAsString()).get("orderId").asText();

        // 7. Cross-trader IDOR blocked (403 ORDER_ACCESS_DENIED)
        SessionHandle beta = loginAs("beta-user", "BetaPassword123!");
        mockMvc.perform(get("/v1/orders/" + alphaOrderId).cookie(beta.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORDER_ACCESS_DENIED"));
        mockMvc.perform(post("/v1/orders/" + alphaOrderId + "/cancel")
                        .cookie(beta.sessionCookie(), beta.xsrfCookie())
                        .header("X-XSRF-TOKEN", beta.xsrfToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORDER_ACCESS_DENIED"));

        // TRADER cannot access /v1/admin/users
        mockMvc.perform(get("/v1/admin/users").cookie(alpha.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // 8. Instant session revocation when ADMIN disables alpha-user (H2)
        mockMvc.perform(post("/v1/admin/users/" + alphaUserId + "/disable")
                        .cookie(admin.sessionCookie(), admin.xsrfCookie())
                        .header("X-XSRF-TOKEN", admin.xsrfToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/v1/orders").cookie(alpha.sessionCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        // Disabled user cannot log back in (identical 401 AUTHENTICATION_FAILED)
        Cookie xsrfDis = fetchCsrfCookie();
        mockMvc.perform(post("/v1/auth/login")
                        .cookie(xsrfDis)
                        .header("X-XSRF-TOKEN", xsrfDis.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alpha-user","password":"AlphaPassword123!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_FAILED"))
                .andExpect(jsonPath("$.detail").value("Invalid credentials"));

        // 9. Account lockout after 5 consecutive bad logins + audit row LOGIN_LOCKED
        for (int i = 0; i < 5; i++) {
            Cookie x = fetchCsrfCookie();
            mockMvc.perform(post("/v1/auth/login")
                            .cookie(x)
                            .header("X-XSRF-TOKEN", x.getValue())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"beta-user","password":"WrongPassword123!"}
                                    """))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_FAILED"));
        }
        Long lockedEvents = jdbcClient.sql(
                        "SELECT COUNT(*) FROM auth_audit_events WHERE username = 'beta-user' AND event_type = 'LOGIN_LOCKED'")
                .query(Long.class).single();
        assertEquals(1L, lockedEvents);

        // Even correct password fails while locked
        Cookie xsrfLock = fetchCsrfCookie();
        mockMvc.perform(post("/v1/auth/login")
                        .cookie(xsrfLock)
                        .header("X-XSRF-TOKEN", xsrfLock.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"beta-user","password":"BetaPassword123!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_FAILED"));

        // 10. Session rotation on re-login & logout invalidates DB session
        SessionHandle viewer2 = loginAs("viewer-user", "ViewerPassword123!");
        assertNotEquals(viewer.sessionCookie().getValue(), viewer2.sessionCookie().getValue());
        mockMvc.perform(post("/v1/auth/logout")
                        .cookie(viewer2.sessionCookie(), viewer2.xsrfCookie())
                        .header("X-XSRF-TOKEN", viewer2.xsrfToken()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/v1/auth/me").cookie(viewer2.sessionCookie()))
                .andExpect(status().isUnauthorized());

        // 11. Actuator RBAC: health probes public; /actuator/metrics & /info restricted to ADMIN
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/metrics").cookie(viewer.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
        mockMvc.perform(get("/actuator/metrics").cookie(admin.sessionCookie()))
                .andExpect(status().isOk());

        // 12. Missing authenticatedAt attribute fails closed (401 + session deleted)
        SessionHandle viewerNoAttr = loginAs("viewer-user", "ViewerPassword123!");
        @SuppressWarnings("unchecked")
        var repo = (org.springframework.session.SessionRepository<Session>) sessionRepository;
        String viewerUserId = objectMapper.readTree(
                        mockMvc.perform(get("/v1/auth/me").cookie(viewerNoAttr.sessionCookie()))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString())
                .get("userId").asText();
        for (Session s : sessionRepository.findByPrincipalName(viewerUserId).values()) {
            s.removeAttribute(AbsoluteSessionTimeoutFilter.SESSION_AUTHENTICATED_AT);
            repo.save(s);
        }
        mockMvc.perform(get("/v1/auth/me").cookie(viewerNoAttr.sessionCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
        assertTrue(sessionRepository.findById(viewerNoAttr.sessionCookie().getValue()) == null,
                "Session missing authenticatedAt must fail closed and be deleted");

        // 13. Absolute 8h timeout filter against REAL PostgreSQL-backed Spring Session
        var adminSessions = sessionRepository.findByPrincipalName(adminId);
        assertEquals(1, adminSessions.size());
        Session realAdminSession = adminSessions.values().iterator().next();
        realAdminSession.setAttribute(
                AbsoluteSessionTimeoutFilter.SESSION_AUTHENTICATED_AT,
                Instant.now().minus(9, ChronoUnit.HOURS));
        repo.save(realAdminSession);

        mockMvc.perform(get("/v1/auth/me").cookie(admin.sessionCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
        assertTrue(sessionRepository.findByPrincipalName(adminId).isEmpty(),
                "Expired session row must be deleted from PostgreSQL");
    }
}
