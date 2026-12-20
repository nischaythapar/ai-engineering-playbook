# Authentication & Authorization Design Proposal — eTrading Exchange Simulator

> **Status:** `Proposed` (v1.1 — incorporates independent security & architecture review findings: **4 High, 8 Medium, 8 Low**) — **Awaiting user approval. No application code, migrations, or backlog files have been modified yet.**  
> **Scope:** Educational simulator only. Fictional instruments (`ACME`, `NOVA`, `KITE`), synthetic data, demo user accounts only.  
> **Core Principle:** Replace the simulated `X-Trader-Id` header with server-side, PostgreSQL-backed Spring Security sessions before any public cloud deployment — with **zero** JWT, OAuth, Redis, or external identity providers.

---

## 1. Authentication Architecture Proposal

### 1.1 Why Server-Side Sessions (Not JWT / OAuth / Redis)?

- **No JWT:** JWTs cannot be revoked instantly when an `ADMIN` disables a demo account without introducing a server-side denylist (which defeats the point of stateless tokens). Server-side sessions give instant revocation in one SQL `DELETE`.
- **No OAuth / External IdP:** Adds third-party vendor coupling, callback complexity, and account setup friction for a single-VM educational simulator.
- **No Redis:** Avoids a new infrastructure dependency (preserving [ADR-0004](./adr/ADR-0004-defer-kafka-redis-microservices.md)). PostgreSQL 16 is already deployed and handles session reads/writes effortlessly at educational demo scale.
- **Minimal new dependencies (`pom.xml`):**
  - `org.springframework.boot:spring-boot-starter-security`
  - `org.springframework.session:spring-session-jdbc`

### 1.2 Session & Cookie Model

| Setting | Local (`local` profile) | Production (`prod` profile) |
| :--- | :--- | :--- |
| Session store | PostgreSQL (`spring-session-jdbc`) | PostgreSQL (`spring-session-jdbc`) |
| Schema management | Flyway (`V6`); `spring.session.jdbc.initialize-schema: never` | Same |
| Spring Boot cookie props | `server.servlet.session.cookie.name=EXCHANGE_SID`, `http-only=true`, `same-site=Lax`, `path=/`, host-only (`domain` unset for Vite proxy) | Same + **`secure=true`** (explicitly set in `application-prod.yml`, not inferred solely from headers) |
| `SPRING_SESSION.PRINCIPAL_NAME` | Immutable canonical `user_id.toString()` (avoids any username-casing revocation mismatch) | Same |
| Idle timeout | `30m` (`MAX_INACTIVE_INTERVAL = 1800`) | `30m` |
| Absolute lifetime | `8h` (`authenticatedAt` attribute set at login, enforced by a dedicated `OncePerRequestFilter` using injected `Clock`) | `8h` |
| Session fixation | `changeSessionId()` on login (rotates both `EXCHANGE_SID` and `SPRING_SESSION.SESSION_ID`; old ID rejected). Logging in while already authenticated deletes the old session and replaces `SecurityContext`. | Same |
| Logout | Deletes session row from `SPRING_SESSION`, expires cookie, clears `SecurityContext` | Same |
| Expired cleanup | Spring Session JDBC scheduled cleanup deletes expired rows; `SESSION_EXPIRED` audit events are emitted only on active/lazy timeout detection in the filter (not background batch cleanup). | Same |

### 1.3 Password Hashing, Timing Safety & Brute-Force Protection

- **`BCryptPasswordEncoder(12)`** (strength `12` configurable via `exchange.auth.bcrypt-strength`, validated `>= 10` at startup). Enforce **min `12` characters** and **max `72` UTF-8 bytes** (BCrypt's hard input limit) on account creation and password reset.
- **Constant-time failure response (anti-enumeration):**
  - Precompute a dummy BCrypt hash at startup using the configured cost factor.
  - On `POST /v1/auth/login`, **always** run `passwordEncoder.matches(rawPassword, user != null ? user.passwordHash() : dummyHash)` — even for unknown, disabled, or locked accounts — before returning the uniform `401 Unauthorized` (`errorCode: "AUTHENTICATION_FAILED"`, detail `"Invalid credentials"`).
- **Atomic lockout without permanent admin DoS:**
  - Normalize `username` via `trim().toLowerCase(Locale.ROOT)` (reject `> 64` chars with `400 VALIDATION_FAILED` before any audit insert).
  - Track `failed_login_attempts` and `locked_until` using **atomic SQL updates** (never Java read-modify-write).
  - When `locked_until <= NOW()`, reset `failed_login_attempts = 0` before counting new failures.
  - After **5** consecutive failures, set `locked_until = NOW() + interval '15 minutes'`; **do not** extend `locked_until` on attempts made while already locked.
  - **Admin DoS mitigation:** Never use a predictable bootstrap username like `admin`. Combine per-IP / per-`(ip, username)` in-app login throttling with a bounded BCrypt concurrency semaphore (protects the 2-OCPU ARM64 VM from CPU exhaustion — standard `caddy:2-alpine` does **not** include `caddy-ratelimit` without a custom `xcaddy` build).
  - **Break-glass recovery:** Document the operator PostgreSQL unlock command (`UPDATE app_users SET failed_login_attempts = 0, locked_until = NULL WHERE LOWER(username) = '...';`) in `DEPLOYMENT.md`.

### 1.4 Server-Controlled Trader Identity & Legacy `X-Trader-Id`

- Each `TRADER` account has an immutable, server-assigned `trader_id` (`VARCHAR(64) UNIQUE NOT NULL`, matching `\A[a-zA-Z0-9_-]{3,64}\z`) stored in `app_users`.
- `OrderController` resolves `traderId` **exclusively** from the authenticated `ExchangeUserPrincipal` in `SecurityContextHolder` — **never** from an HTTP header.
- Any client-supplied `X-Trader-Id` header is **completely ignored** (never used for authorization or order ownership). Idempotency keys become `(session.traderId, clientOrderId)`.
- **Historical `trader_id` reuse warning:** Admin API/UI docs must warn that assigning an existing historical `orders.trader_id` to a new `TRADER` grants access to that historical trader's orders and idempotency namespace.
- **Invariants preserved:** Matching engine, `OrderBook`, `Order` state machine, deterministic `OrderId`/`TradeId`, `accepted_engine_seq`, and `CommandPersistenceService` transactions are **100% unchanged**.

### 1.5 CSRF Protection (Spring Security 6.3 SPA Pattern)

- Enable Spring Security CSRF using **`CookieCsrfTokenRepository.withHttpOnlyFalse()`** with an explicit cookie customizer:
  - `setCookieCustomizer(c -> c.secure(isProd).sameSite("Lax").path("/"))` (Spring Security does **not** automatically inherit `server.servlet.session.cookie.secure`!).
- Use Spring Security 6's official **`SpaCsrfTokenRequestHandler`** pattern: plain token matching for `X-XSRF-TOKEN` header requests, delegating to `XorCsrfTokenRequestAttributeHandler` otherwise (preserves BREACH protection).
- **Eager deferred token loading:** Spring Security 6.3 defers CSRF token generation by default. `GET /v1/auth/csrf` **must** eagerly invoke `csrfToken.getToken()` so `Set-Cookie: XSRF-TOKEN=...` is emitted on cold load.
- **Post-login / post-logout CSRF rotation:** Spring Security clears/rotates the CSRF token on login and logout; the SPA must re-fetch `GET /v1/auth/csrf` (or the backend eagerly re-emits the cookie) immediately after login/logout so the next mutating request does not fail with `403 CSRF_INVALID`.
- **Never** disable CSRF globally (`http.csrf(AbstractHttpConfigurer::disable)` is forbidden for cookie-authenticated endpoints).

### 1.6 Bootstrap Admin (Zero Hardcoded Credentials)

- **No default password** is ever written into source code, YAML, Flyway migrations, or Git.
- On startup, a `BootstrapAdminInitializer` checks `SELECT COUNT(*) FROM app_users`:
  - If `0` **and** both `EXCHANGE_BOOTSTRAP_ADMIN_USERNAME` and `EXCHANGE_BOOTSTRAP_ADMIN_PASSWORD` env vars are non-blank, it inserts the initial `ADMIN` user (BCrypt-hashed, `trader_id = NULL`, logged as `ADMIN_BOOTSTRAPPED` without printing the password).
  - If `0` and env vars are unset, it logs a clear `WARN` and refuses to invent credentials.
  - If `>= 1`, it does nothing (idempotent across restarts).

### 1.7 Frontend Flow

1. On app load, call `GET /v1/auth/me` (and `GET /v1/auth/csrf` if cookie absent).
2. **`401 Unauthorized`:** Render the dedicated **Login Screen** (`LoginScreen.tsx`) — clean username/password form, generic error banner on failure, session-expired notice when redirected from an active session, and educational simulator disclaimer.
3. **Authenticated:**
   - **`TRADER`:** Full trading dashboard (`OrderEntryForm`, `OrderBookLadder`, `TradeTape`, `OrdersPanel`). Top bar shows authenticated `username` + server-assigned `traderId` (**read-only badge**, replacing the editable `Trader` text box) + **Logout** button.
   - **`VIEWER`:** Read-only market view (`MarketStatsStrip`, `OrderBookLadder`, `TradeTape`); order entry and personal order panel hidden.
   - **`ADMIN`:** Dedicated **Admin Users Panel** (create demo account, disable/enable account, reset password) + read-only market view; trading controls hidden unless user is a `TRADER`.
4. Any API response returning `401` clears local user state and returns immediately to the Login Screen with `"Your session has expired. Please sign in again."`

---

## 2. API Contract Changes (Proposed `API_SPEC.md` v1.3)

### 2.1 New Endpoints

| Method | Path | Role | CSRF | Status Codes | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `GET` | `/v1/auth/csrf` | Public | Safe | `204` | Issues `XSRF-TOKEN` cookie if absent |
| `POST` | `/v1/auth/login` | Public | Yes | `200`, `400`, `401` | JSON `{ "username", "password" }`; sets `EXCHANGE_SID` cookie; returns `{ "userId", "username", "role", "traderId" }` |
| `POST` | `/v1/auth/logout` | Authenticated | Yes | `204`, `401` | Invalidates DB session row, expires cookie |
| `GET` | `/v1/auth/me` | Authenticated | Safe | `200`, `401` | Returns `{ "userId", "username", "role", "traderId" }` |
| `GET` | `/v1/admin/users` | `ADMIN` | Safe | `200`, `401`, `403` | Lists users (**never** returns `password_hash`) |
| `POST` | `/v1/admin/users` | `ADMIN` | Yes | `201`, `400`, `401`, `403`, `409` | Creates `TRADER` / `VIEWER` / `ADMIN` demo account (password **12 chars min, 72 UTF-8 bytes max**; `traderId` required iff `role == TRADER`) |
| `POST` | `/v1/admin/users/{userId}/disable` | `ADMIN` | Yes | `200`, `401`, `403`, `404`, `409` | Sets `enabled = false`, **immediately deletes all DB sessions** (`WHERE PRINCIPAL_NAME = user_id::text`) in the same transaction. Checks `FOR UPDATE` on enabled `ADMIN`s to reject self-disable and last-admin disable (`409`). |
| `POST` | `/v1/admin/users/{userId}/enable` | `ADMIN` | Yes | `200`, `401`, `403`, `404` | Sets `enabled = true`, clears `failed_login_attempts` / `locked_until` |
| `POST` | `/v1/admin/users/{userId}/reset-password` | `ADMIN` | Yes | `204`, `400`, `401`, `403`, `404` | Sets new BCrypt hash (12 chars min, 72 UTF-8 bytes max), clears lockout, **invalidates all active sessions** (allowed for self; signs admin out immediately) |

### 2.2 Changes to Existing Endpoints

| Endpoint | Previous (v1.2) | Proposed (v1.3) |
| :--- | :--- | :--- |
| `POST /v1/orders` | Required `X-Trader-Id` header | Requires `TRADER` session + `X-XSRF-TOKEN`; ignores `X-Trader-Id`; `traderId` from session (`401` unauthenticated, `403` if `VIEWER`/`ADMIN`) |
| `POST /v1/orders/{orderId}/cancel` | Required `X-Trader-Id` header | Requires `TRADER` session + `X-XSRF-TOKEN` + order owner match (`401`, `403`) |
| `GET /v1/orders` | Required `X-Trader-Id` header | Requires `TRADER` session; strictly scoped to session `traderId` (`401`, `403`) |
| `GET /v1/orders/{orderId}` | Required `X-Trader-Id` header | Requires `TRADER` session + owner match (`401`, `403`) |
| `GET /v1/instruments/**` | Public | Requires any authenticated session (`ADMIN`, `TRADER`, or `VIEWER`) — `401` if unauthenticated |
| `/actuator/health/liveness`, `/actuator/health/readiness` | Public local probe | Remain public for Docker/orchestrator probes (zero details, `show-details: never`); all other `/actuator/**` denied externally at Caddy |

### 2.3 New Stable Error Codes (`application/problem+json`)

| HTTP | `errorCode` | Meaning |
| :--- | :--- | :--- |
| `401` | `AUTHENTICATION_REQUIRED` | Missing, expired, or invalidated session cookie |
| `401` | `AUTHENTICATION_FAILED` | Bad username/password, disabled, or locked account (uniform message) |
| `403` | `ACCESS_DENIED` | Insufficient role (`VIEWER`/`ADMIN` calling trading endpoints, non-`ADMIN` calling `/v1/admin/**`) |
| `403` | `ORDER_ACCESS_DENIED` | Cross-trader ownership mismatch on `GET /v1/orders/{id}` or `POST /v1/orders/{id}/cancel` |
| `403` | `CSRF_INVALID` | Missing or mismatched `X-XSRF-TOKEN` header |
| `409` | `USER_ALREADY_EXISTS` | Duplicate `username` or `traderId` |
| `409` | `SELF_DISABLE_FORBIDDEN` | Admin attempted to disable their own active account (or last remaining enabled `ADMIN`) |

*(All Spring Security `401`/`403` `ProblemDetail` responses must echo `X-Correlation-Id` and set `correlationId`.)*

---

## 3. Database Schema Proposal (Append-Only Migrations)

Existing migrations **`V1`–`V4` remain untouched**. Zero changes to `instruments`, `orders`, `executions`, or `order_events`; zero historical trading data deleted.

### 3.1 `V5__create_auth_users_and_audit.sql`

```sql
CREATE TABLE app_users (
    user_id               UUID         PRIMARY KEY,
    username              VARCHAR(64)  NOT NULL,
    password_hash         VARCHAR(100) NOT NULL, -- BCrypt hash only
    role                  VARCHAR(16)  NOT NULL CHECK (role IN ('ADMIN', 'TRADER', 'VIEWER')),
    trader_id             VARCHAR(64)  NULL UNIQUE,
    enabled               BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_login_attempts INT          NOT NULL DEFAULT 0 CHECK (failed_login_attempts >= 0),
    locked_until          TIMESTAMPTZ  NULL,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_app_users_username_norm CHECK (username ~ '^[a-z0-9._-]{3,64}$'),
    CONSTRAINT ck_app_users_bcrypt_hash CHECK (password_hash ~ '^\$2[aby]\$[0-9]{2}\$.{53}$'),
    CONSTRAINT ck_app_users_trader_id_by_role CHECK (
        (role = 'TRADER' AND trader_id IS NOT NULL AND trader_id ~ '^[a-zA-Z0-9_-]{3,64}$') OR
        (role IN ('ADMIN', 'VIEWER') AND trader_id IS NULL)
    )
);

CREATE UNIQUE INDEX uq_app_users_username_lower ON app_users (LOWER(username));

-- Append-only security audit log (default FK NO ACTION intentionally prevents deleting audited users).
-- NEVER stores passwords, hashes, or session IDs.
CREATE TABLE auth_audit_events (
    event_id        BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    event_type      VARCHAR(32)  NOT NULL CHECK (
                        event_type IN (
                            'LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGIN_LOCKED',
                            'LOGOUT', 'SESSION_EXPIRED',
                            'ADMIN_BOOTSTRAPPED', 'USER_CREATED',
                            'USER_DISABLED', 'USER_ENABLED', 'PASSWORD_RESET'
                        )
                    ),
    actor_user_id   UUID         NULL REFERENCES app_users (user_id),
    target_user_id  UUID         NULL REFERENCES app_users (user_id),
    username        VARCHAR(64)  NULL, -- normalized & truncated to max 64 chars
    correlation_id  VARCHAR(64)  NULL,
    occurred_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_auth_audit_occurred_at ON auth_audit_events (occurred_at DESC);
CREATE INDEX idx_auth_audit_target_occurred ON auth_audit_events (target_user_id, occurred_at DESC);
```

### 3.2 `V6__create_spring_session_tables.sql`

Standard Spring Session JDBC 3.3 PostgreSQL DDL:
- `SPRING_SESSION` (`PRIMARY_ID CHAR(36)`, `SESSION_ID CHAR(36)`, `CREATION_TIME BIGINT`, `LAST_ACCESS_TIME BIGINT`, `MAX_INACTIVE_INTERVAL INT`, `EXPIRY_TIME BIGINT`, `PRINCIPAL_NAME VARCHAR(100)`).
- Indexes: `SPRING_SESSION_IX1` (unique on `SESSION_ID`), `SPRING_SESSION_IX2` (on `EXPIRY_TIME`), `SPRING_SESSION_IX3` (on `PRINCIPAL_NAME` — backs instant revocation `DELETE FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?`).
- `SPRING_SESSION_ATTRIBUTES` (`SESSION_PRIMARY_ID CHAR(36)` FK `ON DELETE CASCADE`, `ATTRIBUTE_NAME VARCHAR(200)`, `ATTRIBUTE_BYTES BYTEA`).

---

## 4. Threat Model & Access-Control Matrix

### 4.1 Key Threats & Mitigations

| Threat | Mitigation |
| :--- | :--- |
| **Header spoofing (`X-Trader-Id`)** | Header completely ignored; `traderId` read solely from server-side `ExchangeUserPrincipal`. |
| **Credential stuffing / brute force** | BCrypt cost 12, dummy hash check (no user enumeration), 5-fail / 15-min atomic lockout, in-app login limiter / BCrypt semaphore. |
| **Session hijacking / fixation** | `HttpOnly`, `Secure` (prod), `SameSite=Lax`, `changeSessionId()` on login, `8h` absolute cap + `30m` idle timeout. |
| **CSRF on cookie auth** | Spring Security `CookieCsrfTokenRepository` + `X-XSRF-TOKEN` required on all mutating endpoints (including login/logout). |
| **Cross-trader IDOR** | Service ownership check uses session `traderId` (`403 ORDER_ACCESS_DENIED`); `GET /v1/orders` filters strictly by session `traderId`. |
| **Privilege escalation** | Method/URL RBAC rules deny-by-default (`anyRequest().authenticated()`); `/v1/admin/**` requires `ROLE_ADMIN`; trading endpoints require `ROLE_TRADER`. |
| **Disabled user keeps trading** | `disable` sets `enabled=false` AND deletes all `SPRING_SESSION` rows for `PRINCIPAL_NAME` in the same transaction. |
| **Self-lockout / orphaned admin** | Reject `POST /v1/admin/users/{self}/disable` with `409 SELF_DISABLE_FORBIDDEN`. |
| **Password / session leakage** | Never log `Cookie`, `Set-Cookie`, `X-XSRF-TOKEN`, or request bodies containing `password`; never serialize `password_hash` in DTOs or audit events. |

### 4.2 Access-Control Matrix

| Endpoint | Unauth | `VIEWER` | `TRADER` (own) | `TRADER` (other's order) | `ADMIN` |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `GET /v1/auth/csrf`, `POST /v1/auth/login` | ✅ | ✅ | ✅ | — | ✅ |
| `GET /v1/auth/me`, `POST /v1/auth/logout` | `401` | ✅ | ✅ | — | ✅ |
| `GET /v1/instruments/**` | `401` | ✅ | ✅ | — | ✅ |
| `POST /v1/orders` | `401` | `403` | ✅ | — | `403` |
| `GET /v1/orders` | `401` | `403` | ✅ (own only) | — | `403` |
| `GET /v1/orders/{id}` | `401` | `403` | ✅ | `403` | `403` |
| `POST /v1/orders/{id}/cancel` | `401` | `403` | ✅ | `403` | `403` |
| `/v1/admin/users/**` | `401` | `403` | `403` | — | ✅ |
| `/actuator/health/{liveness,readiness}` | ✅ (no details) | ✅ | ✅ | — | ✅ |
| Other `/actuator/**` | Blocked at Caddy | Blocked | Blocked | — | Blocked |

---

## 5. Test Strategy

1. **Unit tests (`*Test.java`, no Docker):**
   - `BCrypt` hashing / password validation policy (reject `< 12` chars, never store plaintext).
   - `SecurityConfig` matcher & CSRF configuration tests.
   - `BootstrapAdminInitializerTest` (empty + env vars → creates admin; empty + no env vars → no default user; non-empty → no-op).
2. **PostgreSQL integration tests (`AuthSecurityIT.java` via Testcontainers):**
   - **Authentication bypass:** Every protected endpoint (`/v1/orders`, `/v1/instruments/**`, `/v1/admin/**`) returns `401` without a valid session cookie.
   - **Login / logout / fixation:** Valid login sets `HttpOnly`, `SameSite=Lax` cookie and rotates session ID; logout deletes `SPRING_SESSION` row and subsequent requests return `401`.
   - **Failure & lockout:** Wrong password / unknown username / disabled user return identical `401 AUTHENTICATION_FAILED`; 5 consecutive failures lock account for 15 minutes (`LOGIN_LOCKED` audit row).
   - **CSRF protection:** `POST /v1/orders`, `cancel`, `logout`, and `/v1/admin/**` without `X-XSRF-TOKEN` return `403 CSRF_INVALID`; valid token succeeds.
   - **Spoofed `X-Trader-Id` ignored:** Authenticated `trader-alpha` sending `X-Trader-Id: trader-beta` still creates/reads/cancels strictly as `trader-alpha`.
   - **Cross-trader IDOR:** `trader-alpha` cannot `GET` or `cancel` `trader-beta`'s order (`403`).
   - **RBAC matrix:** `VIEWER` gets `403` on trading & admin endpoints; `TRADER` gets `403` on `/v1/admin/**`; `ADMIN` gets `403` on trading endpoints.
   - **Instant revocation on disable / password reset:** Active `TRADER` session receives `401` immediately on next request after `ADMIN` disables account or resets password.
   - **Self-disable protection:** `ADMIN` disabling self returns `409 SELF_DISABLE_FORBIDDEN`.
   - **Historical data intact:** Flyway `V5` + `V6` apply cleanly on top of populated `V1`–`V4` tables with zero rows lost.
   - **Secret cleanliness:** Confirm `GET /v1/admin/users` and `auth_audit_events` never contain passwords, BCrypt hashes, or session IDs.
   - **Cold-load & post-login CSRF:** `GET /v1/auth/csrf` emits `Set-Cookie: XSRF-TOKEN=...`; immediately after `POST /v1/auth/login`, `POST /v1/orders` and `POST /v1/auth/logout` succeed with the refreshed token (and fail `403 CSRF_INVALID` without it).
   - **Absolute `8h` & idle `30m` timeouts:** Backdated `authenticatedAt >= 8h` returns `401 AUTHENTICATION_REQUIRED` and deletes the DB session; verify `MAX_INACTIVE_INTERVAL = 1800`.
   - **Mixed-case login & revocation:** Login with mixed-case username (e.g., `TRADER-ALPHA`), then disable/reset → active session immediately returns `401` (`PRINCIPAL_NAME = user_id`).
   - **Boundary inputs:** `> 64`-char username and `> 72`-byte password return `400`/`401` (never `500`).
   - **Dummy BCrypt & timing safety:** Unit test verifying `passwordEncoder.matches()` runs for unknown, disabled, and locked users.
   - **Correlation ID & prod cookie attrs:** Verify `X-Correlation-Id` echo on `401`/`403` `ProblemDetail`, `EXCHANGE_SID` (`HttpOnly`, `Secure`, `SameSite=Lax`) and `XSRF-TOKEN` (`Secure`, `SameSite=Lax`, not `HttpOnly`) under `prod` profile.
   - **Session rotation:** Pre-login session ID is rejected after `POST /v1/auth/login`, and `SPRING_SESSION.SESSION_ID` differs.
3. **Architecture boundary:** Confirm `domain` and `engine` remain 100% pure Java with zero Spring Security imports (`ArchitectureBoundaryTest`).
4. **Update existing `ExchangeApiIT`:** Authenticate via session cookie + CSRF token in test setup (preserving all existing API contract assertions).

---

## 6. Proposed Backlog Stories (`EP-09: Authentication & Access Control`)

*(Not yet added to `PRODUCT_BACKLOG.md` / `.xlsx` — pending approval.)*

| ID | Feature | Complexity | Priority | Key Acceptance Criteria |
| :--- | :--- | :---: | :---: | :--- |
| `ET-801` | Auth Schema & Spring Session JDBC (`V5`, `V6`) | Small | Critical | `V5`+`V6` apply on empty & populated `V1`–`V4` DB; historical orders untouched; BCrypt-only column; `ck_app_users_trader_id_by_role` enforced |
| `ET-802` | Spring Security Filter Chain, CSRF & Session Config | Large | Critical | Deny-by-default; `EXCHANGE_SID` `HttpOnly`+`SameSite=Lax`+`Secure` (prod); `changeSessionId()`; `CookieCsrfTokenRepository`; uniform `401` `ProblemDetail`; `8h` absolute cap |
| `ET-803` | Auth Endpoints & Bootstrap Admin | Medium | Critical | `/v1/auth/{csrf,login,logout,me}`; 5-fail/15m lockout; env-var-only bootstrap admin (no hardcoded creds); audit log without secrets |
| `ET-804` | Admin User Management API & Session Revocation | Medium | High | `/v1/admin/users/**` (`ROLE_ADMIN` only); create/list/disable/enable/reset-password; instant DB session deletion on disable/reset; `409` on self-disable |
| `ET-805` | Replace `X-Trader-Id` with Session Principal | Medium | Critical | `OrderController` uses `SecurityContext` `traderId` only; client `X-Trader-Id` ignored; RBAC enforced (`VIEWER`/`ADMIN` `403` on trade endpoints) |
| `ET-806` | React Login Screen, Role-Aware UI & Auth IT Suite | Large | Critical | Login screen before dashboard; read-only username/traderId badge; role-specific views (`TRADER`/`VIEWER`/`ADMIN`); `X-XSRF-TOKEN` sent; `AuthSecurityIT` green |

---

## 7. Deployment Implications (`docs/DEPLOYMENT.md`)

- **Removes the `X-Trader-Id` public-exposure blocker** documented in `DEPLOYMENT.md` §3.
- **No longer requires Caddy `basic_auth`** (real Spring Security login replaces it). Note: standard `caddy:2-alpine` does **not** include `caddy-ratelimit` (custom `xcaddy` build required if edge rate limiting is desired), so the backend includes a lightweight bounded in-app login limiter / BCrypt semaphore.
- **Mandatory HTTPS & proxy trust boundary in prod:** `EXCHANGE_SID` and `XSRF-TOKEN` cookies set `Secure=true` explicitly in `application-prod.yml`. `server.forward-headers-strategy: framework` is safe **only** because `backend:8080` is isolated on internal `app_net` (`internal: true` in `DEPLOYMENT.md` §2.3) behind Caddy.
- **Local Vite dev proxy compatibility:** `frontend/vite.config.ts` (`changeOrigin: true`) works cleanly with `SameSite=Lax` host-only cookies (`domain` unset) when `local` profile sets `secure=false`.
- **Break-glass admin unlock:** Document operator PostgreSQL unlock command in `DEPLOYMENT.md` for emergency recovery if the sole `ADMIN` is ever locked out.
- **New env vars in server-side `.env.prod`** (never in Git): `EXCHANGE_BOOTSTRAP_ADMIN_USERNAME`, `EXCHANGE_BOOTSTRAP_ADMIN_PASSWORD`.
- **Database backups automatically include users & sessions** (same PostgreSQL volume & `pg_dump` backup script; zero extra Redis container or memory overhead).
- **Same VM budget:** Fits comfortably within the existing Oracle Cloud Always Free **2 OCPU / 12 GB RAM** ARM64 VM (zero new containers).
