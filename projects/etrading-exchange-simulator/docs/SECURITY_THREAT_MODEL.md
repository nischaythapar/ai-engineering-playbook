# Security Threat Model — eTrading Exchange Simulator

**Status:** Proposed (v1.0)
**Scope Notice:** This is a **local educational simulator** using synthetic instruments and fictional trader accounts. It is **not** hardened for public internet exposure or real financial trading without replacing simulated auth with a real identity provider, adding TLS/network controls, and running an external security review.

---

## 1. Assets & Trust Boundaries

- **Assets:** Integrity of order book & trade history, determinism of `engineSeq`, availability of matching loop, database credentials (local `.env`), log/metric cleanliness.
- **Trust Boundaries:**
  1. HTTP client → Spring Boot REST API (untrusted input boundary).
  2. REST API → Single-writer engine queue (resource/DoS boundary).
  3. Service layer → PostgreSQL (SQL injection & credential boundary).
  4. Application logs/metrics/actuator → Developer/operator viewing surface.

## 2. STRIDE Analysis & v1 Controls

| Threat | Example Attack Scenario | v1 Control | Future Production Gap |
| :--- | :--- | :--- | :--- |
| **Spoofing** | Client sends `X-Trader-Id: trader-beta` to act as another trader | Clearly scoped as **local educational simulation only**; validate header format | Replace with OAuth2/OIDC JWT + mTLS |
| **Tampering** | Mutated JSON with negative qty, huge price, or `priceTicks` on `MARKET` order | Strict Bean Validation + domain value objects + PostgreSQL `CHECK` constraints | Signed FIX/API payloads |
| **Tampering (Replay)** | Reusing `clientOrderId` with altered price/qty | Canonical SHA-256 `request_hash` check → `409 IDEMPOTENCY_PAYLOAD_MISMATCH` | Key expiry/archival policy |
| **Repudiation** | Disputing whether an order was canceled or filled | Immutable append-only `order_events` with `engine_seq`, `correlation_id`, UTC `occurred_at` | Tamper-evident WORM storage |
| **Information Disclosure** | Trader A calls `GET /v1/orders/{traderBOrderId}`; stack trace or SQL leaks in 500s | Owner check (`403 ORDER_ACCESS_DENIED`); RFC 9457 `ProblemDetail` omits stack traces & SQL details | Fine-grained RBAC & audit access logs |
| **Denial of Service** | Flood of orders exhausts heap queue; `GET /trades?limit=1000000` or `depth=10000` | Bounded per-instrument queue (`429 INGRESS_QUEUE_FULL`), hard max `limit=200`, `depth=50`, request body size limit | API gateway rate limiting per trader/IP |
| **Elevation / Misconfig** | Exposing `/actuator/env`, `/actuator/heapdump`, or wildcard CORS | Actuator exposes only `health` & `prometheus` on local/internal port; restrictive dev CORS allowlist | Separate management network & auth |
| **Injection** | Malicious `symbol` / `clientOrderId` / `cursor` in SQL or logs | Parameterized JDBC/SQL only; strict allowlist regexes; structured JSON logging (prevents log forging) | SAST/DAST in CI |

## 3. Secrets, Data & Supply-Chain Controls

- **Zero real credentials:** Local PostgreSQL password loaded from `.env` (gitignored); `.env.example` contains placeholder values only.
- **Zero real market or personal data:** Only fictional symbols (`ACME`, `NOVA`, `KITE`) and synthetic trader IDs (`trader-alpha`, `trader-beta`).
- **Safe logging:** Never log full request headers (in case auth headers are later added) or raw exception stacks to HTTP clients.
- **Minimal dependencies:** Spring Boot Web, Validation, JDBC/JPA, Flyway, PostgreSQL driver, Actuator/Micrometer; JUnit 5, jqwik, Testcontainers, JMH in test/benchmark scopes only. No unvetted third-party trading SDKs.
- **Mandatory fail-safe:** Do not add any broker API clients, live market-data connectors, or outbound order-routing HTTP clients to this project.
