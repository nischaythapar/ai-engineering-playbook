package com.nischay.exchange.api;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nischay.exchange.auth.AuthService;
import com.nischay.exchange.auth.AuthUserRepository;
import com.nischay.exchange.auth.ExchangeUserPrincipal;
import com.nischay.exchange.auth.UserRole;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * End-to-end PostgreSQL-backed REST API contract integration tests (M5 / ET-401..ET-404 + GAP-04 + Auth v1.3).
 */
@SpringBootTest(properties = "exchange.auth.bcrypt-strength=10")
@AutoConfigureMockMvc
@Testcontainers
class ExchangeApiIT {

    private static final ExchangeUserPrincipal ALPHA = new ExchangeUserPrincipal(
            UUID.fromString("00000000-0000-0000-0000-0000000000a1"), "api-alpha-user", UserRole.TRADER, "api-alpha", true);
    private static final ExchangeUserPrincipal BETA = new ExchangeUserPrincipal(
            UUID.fromString("00000000-0000-0000-0000-0000000000b1"), "api-beta-user", UserRole.TRADER, "api-beta", true);
    private static final ExchangeUserPrincipal GAMMA = new ExchangeUserPrincipal(
            UUID.fromString("00000000-0000-0000-0000-0000000000c1"), "api-gamma-user", UserRole.TRADER, "api-gamma", true);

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

    private static final String TEST_PW = "TestPassword123!";
    private static final Map<String, Cookie> SESSION_COOKIES = new ConcurrentHashMap<>();

    @Autowired
    private AuthService authService;

    @Autowired
    private AuthUserRepository authUserRepository;

    @BeforeEach
    void ensureTraderSessions() throws Exception {
        for (ExchangeUserPrincipal p : new ExchangeUserPrincipal[]{ALPHA, BETA, GAMMA}) {
            if (authUserRepository.findByUsername(p.displayUsername()).isEmpty()) {
                authService.createUser(null, p.displayUsername(), TEST_PW, UserRole.TRADER, p.traderId(), "it-seed", false);
            }
            if (!SESSION_COOKIES.containsKey(p.displayUsername())) {
                Cookie xsrf = mockMvc.perform(get("/v1/auth/csrf"))
                        .andExpect(status().isNoContent())
                        .andReturn().getResponse().getCookie("XSRF-TOKEN");
                Cookie sid = mockMvc.perform(post("/v1/auth/login")
                                .cookie(xsrf)
                                .header("X-XSRF-TOKEN", xsrf.getValue())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"username":"%s","password":"%s"}
                                        """.formatted(p.displayUsername(), TEST_PW)))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getCookie("EXCHANGE_SID");
                SESSION_COOKIES.put(p.displayUsername(), sid);
            }
        }
    }

    private static RequestPostProcessor authUser(ExchangeUserPrincipal principal) {
        return request -> {
            Cookie sid = SESSION_COOKIES.get(principal.displayUsername());
            request.setCookies(sid);
            return request;
        };
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void instrumentsAndPaginationCapsFollowApiSpec() throws Exception {
        mockMvc.perform(get("/v1/instruments").with(authUser(ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].symbol", hasItem("ACME")))
                .andExpect(jsonPath("$[*].symbol", hasItem("NOVA")))
                .andExpect(jsonPath("$[*].symbol", hasItem("KITE")));

        mockMvc.perform(get("/v1/instruments/ACME").with(authUser(ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value("ACME"))
                .andExpect(jsonPath("$.tickScale").isNumber())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get("/v1/instruments/ZZZZ").with(authUser(ALPHA)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INSTRUMENT_NOT_FOUND"));

        mockMvc.perform(get("/v1/instruments/ACME/order-book").with(authUser(ALPHA)).param("depth", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/v1/instruments/ACME/trades").with(authUser(ALPHA)).param("limit", "5000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void fullOrderMatchCancelIdempotencyAndListingLifecycle() throws Exception {
        // Unauthenticated request rejected before queue or DB
        mockMvc.perform(post("/v1/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"unauth-1","symbol":"ACME","side":"BUY","orderType":"LIMIT","priceTicks":10000,"quantity":10}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        // Unknown instrument -> 404 unpersisted
        long beforeCount = jdbcClient.sql("SELECT COUNT(*) FROM orders").query(Long.class).single();
        mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"unk-1","symbol":"ZZZZ","side":"BUY","orderType":"LIMIT","priceTicks":10000,"quantity":10}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INSTRUMENT_NOT_FOUND"));
        long afterUnknown = jdbcClient.sql("SELECT COUNT(*) FROM orders").query(Long.class).single();
        assertEquals(beforeCount, afterUnknown);

        // Known-instrument domain rejection -> persisted 422 + idempotent 422 replay
        String rejectBody = """
                {"clientOrderId":"rej-1","symbol":"ACME","side":"BUY","orderType":"MARKET","priceTicks":10000,"quantity":10}
                """;
        MvcResult rej1 = mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectBody))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.orderStatus").value("REJECTED"))
                .andExpect(jsonPath("$.orderId").exists())
                .andExpect(jsonPath("$.reasonCode").value("MARKET_ORDER_PRICE_FORBIDDEN"))
                .andReturn();
        String rejOrderId = objectMapper.readTree(rej1.getResponse().getContentAsString()).get("orderId").asText();

        mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectBody))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string("Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.orderId").value(rejOrderId))
                .andExpect(jsonPath("$.reasonCode").value("MARKET_ORDER_PRICE_FORBIDDEN"));

        // Resting SELL LIMIT -> 201 Created + idempotent 200 replay + 409 mismatch
        String sellBody = """
                {"clientOrderId":"sell-1","symbol":"ACME","side":"SELL","orderType":"LIMIT","priceTicks":10050,"quantity":100}
                """;
        MvcResult sellRes = mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sellBody))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.remainingQty").value(100))
                .andReturn();
        String sellOrderId = objectMapper.readTree(sellRes.getResponse().getContentAsString()).get("orderId").asText();

        mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sellBody))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.orderId").value(sellOrderId));

        mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"sell-1","symbol":"ACME","side":"SELL","orderType":"LIMIT","priceTicks":10060,"quantity":100}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));

        // Crossing BUY LIMIT -> partial fill against resting SELL
        mockMvc.perform(post("/v1/orders")
                        .with(authUser(BETA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"buy-1","symbol":"ACME","side":"BUY","orderType":"LIMIT","priceTicks":10050,"quantity":40}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FILLED"))
                .andExpect(jsonPath("$.filledQty").value(40))
                .andExpect(jsonPath("$.fills", hasSize(1)))
                .andExpect(jsonPath("$.fills[0].priceTicks").value(10050));

        // Lock-free order book snapshot reflects remaining 60 on ask
        mockMvc.perform(get("/v1/instruments/ACME/order-book").with(authUser(ALPHA)).param("depth", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value("ACME"))
                .andExpect(jsonPath("$.bestAskTicks").value(10050))
                .andExpect(jsonPath("$.asks[0].totalQty").value(60));

        // Trade tape returns the fill
        mockMvc.perform(get("/v1/instruments/ACME/trades").with(authUser(ALPHA)).param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trades", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.trades[0].quantity").value(40));

        // Ownership enforcement (403 IDOR check)
        mockMvc.perform(get("/v1/orders/" + sellOrderId).with(authUser(BETA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORDER_ACCESS_DENIED"));

        // Owner reads order with events
        mockMvc.perform(get("/v1/orders/" + sellOrderId).with(authUser(ALPHA)).param("includeEvents", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_FILLED"))
                .andExpect(jsonPath("$.events", hasSize(greaterThanOrEqualTo(2))));

        // Cancel remaining 60 -> 200 CANCELED, repeat -> 409 ORDER_NOT_CANCELABLE
        mockMvc.perform(post("/v1/orders/" + sellOrderId + "/cancel").with(authUser(ALPHA)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.canceledQty").value(60))
                .andExpect(jsonPath("$.reasonCode").value("USER_REQUESTED"));

        mockMvc.perform(post("/v1/orders/" + sellOrderId + "/cancel").with(authUser(ALPHA)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_CANCELABLE"));

        // GAP-04: GET /v1/orders trader scoping, status filter, and cursor pagination
        mockMvc.perform(post("/v1/orders")
                        .with(authUser(ALPHA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"open-nova-1","symbol":"NOVA","side":"BUY","orderType":"LIMIT","priceTicks":5000,"quantity":5}
                                """))
                .andExpect(status().isCreated());

        // Invalid filter / blank / cursor / limit -> 400
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("status", ",,,"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("symbol", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("symbol", "ZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INSTRUMENT_NOT_FOUND"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("limit", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("cursor", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("cursor", "!!!bad!!!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Invalid UUID / unknown UUID / non-owner cancel / correlation echo
        mockMvc.perform(get("/v1/orders/not-a-uuid").with(authUser(ALPHA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/v1/orders/00000000-0000-0000-0000-000000000099")
                        .with(authUser(ALPHA))
                        .header("X-Correlation-Id", "corr-missing-order"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Correlation-Id", "corr-missing-order"))
                .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
        mockMvc.perform(post("/v1/orders/00000000-0000-0000-0000-000000000099/cancel").with(authUser(ALPHA)).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
        mockMvc.perform(post("/v1/orders/" + sellOrderId + "/cancel").with(authUser(BETA)).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORDER_ACCESS_DENIED"));

        // LIMIT without priceTicks -> persisted 422 LIMIT_ORDER_PRICE_REQUIRED
        mockMvc.perform(post("/v1/orders")
                        .with(authUser(GAMMA)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientOrderId":"lim-no-px","symbol":"ACME","side":"BUY","orderType":"LIMIT","quantity":10}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.orderStatus").value("REJECTED"))
                .andExpect(jsonPath("$.reasonCode").value("LIMIT_ORDER_PRICE_REQUIRED"));

        // Exact-multiple page boundary (api-gamma has 1 order, limit=1 -> nextCursor must be null)
        mockMvc.perform(get("/v1/orders").with(authUser(GAMMA)).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders", hasSize(1)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        // Open orders filter returns only NEW/PARTIALLY_FILLED for api-alpha
        mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("status", "NEW,PARTIALLY_FILLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders", hasSize(1)))
                .andExpect(jsonPath("$.orders[0].clientOrderId").value("open-nova-1"))
                .andExpect(jsonPath("$.orders[0].traderId").value("api-alpha"));

        // Cursor pagination across all 3 orders for api-alpha (limit=2) -> last page nextCursor is null
        MvcResult p1 = mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders", hasSize(2)))
                .andReturn();
        JsonNode p1Json = objectMapper.readTree(p1.getResponse().getContentAsString());
        String nextCursor = p1Json.get("nextCursor").asText();
        assertNotNull(nextCursor);

        MvcResult p2 = mockMvc.perform(get("/v1/orders").with(authUser(ALPHA)).param("limit", "2").param("cursor", nextCursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders", hasSize(1)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()))
                .andReturn();
        String p2Id = objectMapper.readTree(p2.getResponse().getContentAsString())
                .get("orders").get(0).get("orderId").asText();
        assertNotEquals(p1Json.get("orders").get(0).get("orderId").asText(), p2Id);
        assertNotEquals(p1Json.get("orders").get(1).get("orderId").asText(), p2Id);
    }
}
