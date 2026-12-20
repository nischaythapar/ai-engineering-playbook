# REST API Specification — eTrading Exchange Simulator

**Status:** Proposed (v1.0)
**Base Path:** `/v1`
**Content Type:** `application/json` (errors use `application/problem+json` per RFC 9457)
**Numeric Rule:** `priceTicks` and `quantity` are JSON integers (64-bit safe strings only if future values exceed JS `Number.MAX_SAFE_INTEGER` `9_007_199_254_740_991`; v1 instrument bounds stay well within safe range). Timestamps are UTC ISO-8601.

---

## 1. Common Headers

| Header | Direction | Required | Notes |
| :--- | :--- | :--- | :--- |
| `X-Trader-Id` | Request | Yes (write & private order reads) | Simulated trader identity (`^[a-zA-Z0-9_-]{3,64}$`). Local educational scope only — see [SECURITY_THREAT_MODEL.md](./SECURITY_THREAT_MODEL.md). |
| `X-Correlation-Id` | Request / Response | Optional in, always echoed out | Generated as UUID if omitted. Returned in responses and error bodies. |
| `Idempotent-Replay` | Response | Conditional | `true` when returning a previously committed result for a duplicate `(X-Trader-Id, clientOrderId)`. |

---

## 2. Endpoint Summary

| Method | Path | Purpose | Idempotent | Auth Scope | Status Codes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `POST` | `/v1/orders` | Submit limit or market order | Yes (`clientOrderId`) | `X-Trader-Id` | `201`, `200` (replay), `400`, `409`, `422`, `429`, `503` |
| `POST` | `/v1/orders/{orderId}/cancel` | Cancel active order | Repeated cancel returns `409` | Owning `X-Trader-Id` | `200`, `403`, `404`, `409`, `429`, `503` |
| `GET` | `/v1/orders/{orderId}` | Retrieve order (+ optional events) | Safe | Owning `X-Trader-Id` | `200`, `403`, `404` |
| `GET` | `/v1/instruments/{symbol}/order-book` | Read L2 order book snapshot | Safe | Public | `200`, `400`, `404` |
| `GET` | `/v1/instruments/{symbol}/trades` | Retrieve trade history (cursor) | Safe | Public | `200`, `400`, `404` |
| `GET` | `/v1/instruments` | List tradable instruments | Safe | Public | `200` |
| `GET` | `/v1/instruments/{symbol}` | Retrieve instrument details | Safe | Public | `200`, `404` |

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

**Domain Rejection Semantics:**
- Syntactically invalid JSON / wrong types / missing required fields → `400 Bad Request` (not persisted).
- Domain validation failures (e.g., `HALTED` instrument, price outside band, misaligned tick/lot) → persisted as `REJECTED` with `reasonCode` so idempotent replay returns the same rejection, and HTTP response is `422 Unprocessable Entity` with the `ProblemDetail` body containing `orderId`, `status: "REJECTED"`, and `reasonCode`. *(Alternative of returning `201` with `status: "REJECTED"` rejected in v1 to keep HTTP status semantics honest for client error monitoring.)*
- Duplicate `(X-Trader-Id, clientOrderId)`:
  - Identical canonical payload hash → `200 OK` with `Idempotent-Replay: true` and the original stored response.
  - Different canonical payload hash → `409 Conflict` (`errorCode: "IDEMPOTENCY_PAYLOAD_MISMATCH"`).

### 3.2 Cancel Order — `POST /v1/orders/{orderId}/cancel`

- Requires matching `X-Trader-Id` (returns `403` if another trader owns the order; `404` if not found).
- On `NEW` or `PARTIALLY_FILLED`: removes remaining quantity from book, returns `200 OK` with updated `OrderResponse` (`status: "CANCELED"`, `canceledQty = previousRemainingQty`, `remainingQty = 0`).
- On `FILLED`, `CANCELED`, or `REJECTED`: returns `409 Conflict` (`errorCode: "ORDER_NOT_CANCELABLE"`).

### 3.3 Retrieve Order — `GET /v1/orders/{orderId}?includeEvents=false`

- Requires matching `X-Trader-Id` (`403` if mismatch, `404` if absent).
- When `includeEvents=true`, attaches `events[]` sorted ascending by `(engineSeq, eventIndex)`.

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
