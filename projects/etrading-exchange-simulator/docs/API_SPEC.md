# REST API Specification — eTrading Exchange Simulator

**Status:** Approved (v1.3 — Spring Security PostgreSQL-backed sessions replacing `X-Trader-Id`; see [AUTH_DESIGN.md](./AUTH_DESIGN.md))
**Base Path:** `/v1`
**Content Type:** `application/json` (errors use `application/problem+json` per RFC 9457)
**Numeric Rule (`F-03`):** Internal Java domain/engine arithmetic uses full signed 64-bit `long` ticks and lots (zero `float`/`double`). At the JSON API boundary, `priceTicks` and `quantity` are JSON integers while instrument limits stay within `9_007_199_254_740_991` (JS safe-integer range). If a future instrument exceeds JS `Number.MAX_SAFE_INTEGER`, that breaking API change must serialize those fields as decimal strings under `/v2`. Decimal display conversion uses `BigDecimal` with `tickScale` and `RoundingMode.UNNECESSARY`. Timestamps are UTC ISO-8601.

---

## 1. Common Headers

| Header | Direction | Required | Notes |
| :--- | :--- | :--- | :--- |
| `Cookie: EXCHANGE_SID=...` | Request | Yes (all `/v1/*` except `csrf`/`login`) | Server-side PostgreSQL session (`HttpOnly`, `SameSite=Lax`, `Secure=true` in `prod`). |
| `X-XSRF-TOKEN` | Request | Yes (mutating requests) | Matches `XSRF-TOKEN` cookie via Spring Security `SpaCsrfTokenRequestHandler`. |
| `X-Trader-Id` | Request | **Ignored** | Legacy v1.2 header; completely ignored. `traderId` comes strictly from the authenticated session principal. |
| `X-Correlation-Id` | Request / Response | Optional in, always echoed out | Generated as UUID if omitted. Returned in responses and error bodies. |
| `Idempotent-Replay` | Response | Conditional | `true` when returning a previously committed result for a duplicate `(session.traderId, clientOrderId)`. |

---

## 2. Endpoint Summary

| Method | Path | Purpose | Idempotent | Auth Scope | Status Codes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `GET` | `/v1/auth/csrf` | Issue `XSRF-TOKEN` cookie | Safe | Public | `204` |
| `POST` | `/v1/auth/login` | Authenticate & create DB session | No | Public (+CSRF) | `200`, `400`, `401`, `403`, `429` |
| `POST` | `/v1/auth/logout` | Destroy DB session & expire cookie | No | Authenticated (+CSRF) | `204`, `401`, `403` |
| `GET` | `/v1/auth/me` | Current user & server `traderId` | Safe | Authenticated | `200`, `401` |
| `GET` | `/v1/admin/users` | List demo accounts | Safe | `ADMIN` | `200`, `401`, `403` |
| `POST` | `/v1/admin/users` | Create demo account | No | `ADMIN` (+CSRF) | `201`, `400`, `401`, `403`, `409` |
| `POST` | `/v1/admin/users/{userId}/disable` | Disable account & revoke sessions | No | `ADMIN` (+CSRF) | `200`, `401`, `403`, `404`, `409` |
| `POST` | `/v1/admin/users/{userId}/enable` | Re-enable account & clear lockout | No | `ADMIN` (+CSRF) | `200`, `401`, `403`, `404` |
| `POST` | `/v1/admin/users/{userId}/reset-password` | Reset password & revoke sessions | No | `ADMIN` (+CSRF) | `204`, `400`, `401`, `403`, `404` |
| `POST` | `/v1/orders` | Submit limit or market order | Yes (`clientOrderId`) | `TRADER` (+CSRF) | `201`, `200` (replay), `400`, `401`, `403`, `409`, `422`, `429`, `503` |
| `POST` | `/v1/orders/{orderId}/cancel` | Cancel active order | Repeated cancel returns `409` | Owning `TRADER` (+CSRF) | `200`, `401`, `403`, `404`, `409`, `429`, `503` |
| `GET` | `/v1/orders` | List caller's orders (filter + cursor) | Safe | `TRADER` | `200`, `400`, `401`, `403`, `404` |
| `GET` | `/v1/orders/{orderId}` | Retrieve order (+ optional events) | Safe | Owning `TRADER` | `200`, `401`, `403`, `404` |
| `GET` | `/v1/instruments/{symbol}/order-book` | Read L2 order book snapshot | Safe | Authenticated | `200`, `400`, `401`, `404` |
| `GET` | `/v1/instruments/{symbol}/trades` | Retrieve trade history (cursor) | Safe | Authenticated | `200`, `400`, `401`, `404` |
| `GET` | `/v1/instruments` | List tradable instruments | Safe | Authenticated | `200`, `401` |
| `GET` | `/v1/instruments/{symbol}` | Retrieve instrument details | Safe | Authenticated | `200`, `401`, `404` |

*(Observability endpoints via Spring Actuator: `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus` — local/internal interface.)*

---

## 3. Endpoint Details & Payloads

### 3.1 Submit Order — `POST /v1/orders`

**Request Body:**

```json
{
  "clientOrderId": "cli-20261220-0001",
  "symbol": "ACME",
  "side": "BUY",
  "orderType": "LIMIT",
  "priceTicks": 10050,
  "quantity": 100
}
```

**Validation Rules:**
- `clientOrderId`: required, `^[a-zA-Z0-9._:-]{1,64}$`.
- `symbol`: required, `^[A-Z0-9]{1,12}$`.
- `side`: required, `BUY | SELL`.
- `orderType`: required, `LIMIT | MARKET`.
- `timeInForce`: optional, `GTC | IOC` (defaults to `GTC` for `LIMIT`, `IOC` for `MARKET`).
- `priceTicks`: required integer `> 0` for `LIMIT`; **must be null/omitted** for `MARKET`.
- `quantity`: required integer `> 0`.

**Response (`201 Created`, `Location: /v1/orders/{orderId}`):**

```json
{
  "orderId": "8f2b9d14-7a3e-4c11-9e10-12a34b56c789",
  "clientOrderId": "cli-20261220-0001",
  "traderId": "trader-alpha",
  "symbol": "ACME",
  "side": "BUY",
  "orderType": "LIMIT",
  "priceTicks": 10050,
  "originalQty": 100,
  "filledQty": 40,
  "remainingQty": 60,
  "canceledQty": 0,
  "status": "PARTIALLY_FILLED",
  "reasonCode": null,
  "acceptedEngineSeq": 42,
  "lastEngineSeq": 42,
  "fills": [
    {
      "tradeId": "c1a9f002-1133-4a5b-8d7e-009988776655",
      "engineSeq": 42,
      "fillIndex": 0,
      "priceTicks": 10040,
      "quantity": 40,
      "executedAt": "2026-12-20T10:00:00.123Z"
    }
  ],
  "createdAt": "2026-12-20T10:00:00.120Z",
  "updatedAt": "2026-12-20T10:00:00.123Z"
}
```

**Domain Rejection & Unknown-Instrument Semantics (`F-01`, `F-07`, `F-11`):**
- Syntactically invalid JSON / wrong types / missing required fields → `400 Bad Request` (not persisted, no `engineSeq`).
- Unknown symbol (`UNKNOWN_INSTRUMENT`) → `404 Not Found` (`errorCode: "INSTRUMENT_NOT_FOUND"`). **Not** persisted in `orders` (no valid `instrument_id` FK exists) and consumes no `engineSeq`. Retrying an unknown symbol simply returns `404` again.
- Domain validation failures on a **known** instrument (e.g., `INSTRUMENT_HALTED`, `PRICE_OUT_OF_BAND`, `PRICE_NOT_ALIGNED`, `QUANTITY_NOT_ALIGNED`, `MARKET_ORDER_PRICE_FORBIDDEN`, `LIMIT_ORDER_PRICE_REQUIRED`, `TIME_IN_FORCE_NOT_SUPPORTED`) → persisted as `REJECTED` (consuming a per-instrument `engineSeq`) and returned as `422 Unprocessable Entity` with RFC 9457 `ProblemDetail` (`status: 422`) containing `orderId`, `orderStatus: "REJECTED"`, and `reasonCode`.
- Duplicate `(X-Trader-Id, clientOrderId)`:
  - Identical canonical payload hash for a previously **accepted** order → `200 OK` with `Idempotent-Replay: true` and the original stored response.
  - Identical canonical payload hash for a previously **persisted `REJECTED`** order → `422 Unprocessable Entity` with `Idempotent-Replay: true` and the original `ProblemDetail` (`status: 422`, `orderId`, `orderStatus: "REJECTED"`, `reasonCode`).
  - Different canonical payload hash → `409 Conflict` (`errorCode: "IDEMPOTENCY_PAYLOAD_MISMATCH"`).

### 3.2 Cancel Order — `POST /v1/orders/{orderId}/cancel` (`F-06`, `F-08`)

- Requires matching `X-Trader-Id` (returns `403` if another trader owns the order; `404` if not found).
- On `NEW` or `PARTIALLY_FILLED`: removes remaining quantity from book, returns `200 OK` with updated `OrderResponse` (`status: "CANCELED"`, `canceledQty = previousRemainingQty`, `remainingQty = 0`, `reasonCode = "USER_REQUESTED"`).
- On `FILLED`, `CANCELED`, or `REJECTED`: returns `409 Conflict` (`errorCode: "ORDER_NOT_CANCELABLE"`).
- **Cancel Retry Policy (v1):** Repeated cancel requests after a client timeout are **not** deduplicated by a separate cancel-idempotency key in v1. If a client receives `409 ORDER_NOT_CANCELABLE` after a timeout, it should call `GET /v1/orders/{orderId}` to inspect the authoritative terminal state. Adding an optional `Idempotency-Key` header for cancels is deferred as a v2 enhancement.
- **No In-Place Replace:** No `PUT`/`PATCH` order amend endpoint exists in v1. Cancel-and-resubmit creates a new order with lower FIFO priority.

### 3.3 Retrieve Order — `GET /v1/orders/{orderId}?includeEvents=false`

- Requires matching `X-Trader-Id` (`403` if mismatch, `404` if absent).
- When `includeEvents=true`, attaches `events[]` sorted ascending by `(engineSeq, eventIndex)`.

### 3.3b List Orders — `GET /v1/orders` (`GAP-04`)

Retrieves orders belonging strictly to the caller's simulated `X-Trader-Id`, ordered newest-first by `(created_at DESC, order_id DESC)`.

> **Security Note:** `X-Trader-Id` is a simulated local identity header, **not** cryptographic authentication. See [SECURITY_THREAT_MODEL.md](./SECURITY_THREAT_MODEL.md) and [DEPLOYMENT.md](./DEPLOYMENT.md).

**Query Parameters:**
- `symbol`: optional instrument symbol (`^[A-Z0-9]{1,12}$`). Returns `404 INSTRUMENT_NOT_FOUND` if unknown.
- `status`: optional comma-separated subset of `NEW,PARTIALLY_FILLED,FILLED,CANCELED,REJECTED` (e.g., `status=NEW,PARTIALLY_FILLED` for open orders). Unknown values return `400 VALIDATION_FAILED`.
- `limit`: optional integer, default `50`, min `1`, max `200`. Out-of-range returns `400 VALIDATION_FAILED`.
- `cursor`: optional opaque base64url token encoding `(createdAt, orderId)` — **never** `OFFSET`. Invalid token returns `400 VALIDATION_FAILED`.

**Response (`200 OK`):**

```json
{
  "orders": [
    {
      "orderId": "8f2b9d14-7a3e-4c11-9e10-12a34b56c789",
      "clientOrderId": "cli-20261220-0001",
      "traderId": "trader-alpha",
      "symbol": "ACME",
      "side": "BUY",
      "orderType": "LIMIT",
      "priceTicks": 10050,
      "originalQty": 100,
      "filledQty": 40,
      "remainingQty": 60,
      "canceledQty": 0,
      "status": "PARTIALLY_FILLED",
      "reasonCode": null,
      "acceptedEngineSeq": 42,
      "lastEngineSeq": 42,
      "createdAt": "2026-12-20T10:00:00.120Z",
      "updatedAt": "2026-12-20T10:00:00.123Z"
    }
  ],
  "nextCursor": null
}
```

### 3.4 Retrieve Order Book — `GET /v1/instruments/{symbol}/order-book?depth=10`

- `depth`: optional integer, default `10`, min `1`, max `50`.

```json
{
  "symbol": "ACME",
  "tickScale": 2,
  "asOfEngineSeq": 42,
  "bestBidTicks": 10050,
  "bestAskTicks": 10075,
  "spreadTicks": 25,
  "bids": [
    { "priceTicks": 10050, "totalQty": 60, "orderCount": 1 },
    { "priceTicks": 10025, "totalQty": 200, "orderCount": 2 }
  ],
  "asks": [
    { "priceTicks": 10075, "totalQty": 150, "orderCount": 3 }
  ],
  "capturedAt": "2026-12-20T10:00:00.125Z"
}
```

### 3.5 Retrieve Trade History — `GET /v1/instruments/{symbol}/trades?limit=50&cursor=<opaque>`

- Ordered newest-first: `(engine_seq DESC, fill_index DESC)`.
- `limit`: default `50`, min `1`, max `200`.
- `cursor`: opaque base64url token encoding `(engineSeq, fillIndex)` — **never** `OFFSET`.

```json
{
  "symbol": "ACME",
  "trades": [
    {
      "tradeId": "c1a9f002-1133-4a5b-8d7e-009988776655",
      "engineSeq": 42,
      "fillIndex": 0,
      "aggressorSide": "BUY",
      "priceTicks": 10040,
      "quantity": 40,
      "executedAt": "2026-12-20T10:00:00.123Z"
    }
  ],
  "nextCursor": "NDI6MA"
}
```

### 3.6 Retrieve Instruments — `GET /v1/instruments` & `GET /v1/instruments/{symbol}`

Returns `symbol`, `name`, `tickScale`, `tickSizeTicks`, `lotSize`, `minPriceTicks`, `maxPriceTicks`, `minQuantity`, `maxQuantity`, `status`.

---

## 4. Standard Error Contract (RFC 9457 `ProblemDetail`)

```json
{
  "type": "urn:exchange-sim:error:PRICE_OUT_OF_BAND",
  "title": "Order Rejected",
  "status": 422,
  "detail": "priceTicks 50 is below minimum 100 for ACME",
  "instance": "/v1/orders",
  "errorCode": "PRICE_OUT_OF_BAND",
  "correlationId": "d92f1a8e-0b44-4d1c-9d1a-556677889900",
  "errors": []
}
```

### Stable Error Codes

| HTTP Status | `errorCode` | Meaning |
| :--- | :--- | :--- |
| `400` | `VALIDATION_FAILED` | Malformed JSON, invalid header, missing required field, invalid query param |
| `403` | `ORDER_ACCESS_DENIED` | `X-Trader-Id` does not own target order |
| `404` | `INSTRUMENT_NOT_FOUND` / `ORDER_NOT_FOUND` | Unknown symbol or orderId |
| `409` | `IDEMPOTENCY_PAYLOAD_MISMATCH` | Same `(traderId, clientOrderId)` reused with different body |
| `409` | `ORDER_NOT_CANCELABLE` | Order is already `FILLED`, `CANCELED`, or `REJECTED` |
| `422` | `INSTRUMENT_HALTED`, `PRICE_OUT_OF_BAND`, `PRICE_NOT_ALIGNED`, `QUANTITY_NOT_ALIGNED`, `MARKET_ORDER_PRICE_FORBIDDEN`, `LIMIT_ORDER_PRICE_REQUIRED` | Domain rejection |
| `429` | `INGRESS_QUEUE_FULL` | Bounded instrument queue saturated (includes `Retry-After`) |
| `503` | `PARTITION_RECOVERING` | Instrument partition reloading state after ambiguous DB error |

## 5. Versioning & Backward Compatibility

- URI prefix `/v1`. Additive optional response fields are backward compatible.
- Breaking changes (removing/renaming fields, tightening validation, changing numeric format or status code semantics) require `/v2` and a documented ADR.
