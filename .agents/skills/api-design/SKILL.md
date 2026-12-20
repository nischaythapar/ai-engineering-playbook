---
name: api-design
description: >-
  Designs and reviews REST APIs covering resource modeling, HTTP semantics,
  pagination, input validation, error contracts, versioning, idempotency, and
  backward compatibility. Use when specifying new endpoints, reviewing OpenAPI
  or controller contracts, or evolving existing APIs.
---

# API Design

## Activation Criteria

- **Use when:** Designing a new REST API spec, adding/modifying HTTP endpoints, defining error or pagination contracts, adding idempotency, or evaluating breaking API changes.
- **Do not use when:** Reviewing internal non-HTTP domain algorithms with no external contract change.

## Operating Procedure

1. **Model resources & lifecycle.** Name plural noun resources reflecting domain concepts (e.g., `/v1/orders`, `/v1/instruments/{symbol}/order-book`, `/v1/trades`), not RPC verbs — except explicit state-transition actions where clearer (e.g., `POST /v1/orders/{orderId}/cancel` or `DELETE /v1/orders/{orderId}` with unambiguous semantics).
2. **Choose precise HTTP methods & status codes.**
   - `POST` (create/command) → `201 Created` (with `Location` header) or `200`/`202` when async; document exact semantics for rejected domain commands (`422` vs. `201` with `REJECTED` status — be explicit and consistent).
   - `GET` (safe, idempotent) → `200 OK` / `404 Not Found`.
   - `DELETE` (idempotent cancellation/removal) → `200`/`204` or `409 Conflict` if terminal state prohibits transition.
   - `400` malformed syntax/type, `401` unauthenticated, `403` forbidden, `409` state/idempotency conflict, `422` domain validation failure, `429` rate limit.
3. **Define exact schemas & representations.**
   - Never expose ORM entities directly; specify explicit request/response DTOs.
   - Specify exact numeric representations (integer `priceTicks`/`quantity` or decimal string — never ambiguous JSON floats for money/prices).
   - Use UTC ISO-8601 timestamps (`2026-12-20T10:00:00.123Z`) and explicit enum values.
   - State required vs. optional fields, nullability, min/max bounds, and regex/format constraints.
4. **Design pagination, filtering & sorting.**
   - Prefer **cursor-based pagination** for append-heavy ordered feeds (trades, events, order history) to avoid deep `OFFSET` cost and skipped/duplicated rows under concurrent writes.
   - Cap `limit` server-side (e.g., default `50`, max `200`).
   - Allowlist sortable columns and filter parameters explicitly.
5. **Define error contracts.**
   - Use a single uniform format (e.g., RFC 9457 `ProblemDetail`: `type`, `title`, `status`, `detail`, `instance`, plus stable `errorCode`, `correlationId`, and field-level `errors[]`).
   - Guarantee no stack traces, SQL errors, or internal class names leak to clients.
6. **Design idempotency.**
   - Require `Idempotency-Key` (or domain-natural `clientOrderId`) on state-mutating commands that clients may retry.
   - Define exact replay semantics: same key + identical payload returns original result; same key + **different** payload returns `409 Conflict` (or `422` consistently); define retention window and concurrency handling (atomic DB unique constraint).
7. **Plan versioning & backward compatibility.**
   - Distinguish **additive** (new optional response fields, new endpoints) from **breaking** changes (removing/renaming fields, tightening validation, changing semantics/status codes, adding required request fields).
   - Use explicit versioning (`/v1/...`) and deprecation headers/timelines before removing old contracts.
8. **Check observability & security.** Require `X-Correlation-Id` echo/generation, auth scope per endpoint, rate limits, and OpenAPI sync.

## Required Tools & Evidence

- Domain model, PRD/requirements, existing OpenAPI/controllers, and client consumers (if any).
- Exact examples of valid requests, successful responses, replays, and error responses.

## Expected Output Format

```markdown
## API Contract: <Endpoint / Resource Group>

### 1. Endpoint Summary Table
| Method | Path | Purpose | Idempotent | Auth | Status Codes |
| :--- | :--- | :--- | :--- | :--- | :--- |

### 2. Request / Response Schemas & Validation Rules
### 3. Error Contract & Edge Cases (Conflict, Duplicate, Terminal State)
### 4. Pagination, Ordering & Consistency Semantics
### 5. Versioning & Backward Compatibility Impact
### 6. Concrete Example Payloads (Success, Idempotent Replay, Error)
```

## Verification Checklist

- [ ] Resource names, HTTP methods, and status codes are consistent across all endpoints.
- [ ] Exact numeric, timestamp, and enum formats specified (no ambiguous floats for prices/money).
- [ ] All mutating retryable endpoints specify idempotency key + payload-mismatch behavior.
- [ ] Pagination has server-enforced max limits and handles concurrent inserts cleanly.
- [ ] Single uniform error format with stable `errorCode` and `correlationId`.
- [ ] Breaking vs. additive compatibility evaluated.
- [ ] Example JSON payloads match the documented schema byte-for-byte.

## Common Failure Modes

- **Returning HTTP `200` for failures** with `{ "ok": false }`, breaking HTTP tooling and monitoring.
- **Accepting the same `Idempotency-Key` with a mutated payload** and silently returning the stale result.
- **Unbounded list endpoints** without default/max page limits.
- **Using JSON floating-point numbers for prices** causing rounding discrepancies across clients.
- **Leaking JPA entity graphs** directly as JSON responses, coupling wire contracts to database columns.
