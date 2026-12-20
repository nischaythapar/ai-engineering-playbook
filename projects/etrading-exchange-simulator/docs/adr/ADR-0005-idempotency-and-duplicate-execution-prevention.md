# ADR-0005: Request Idempotency and Duplicate-Execution Prevention

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Safe client retries after network timeouts, zero duplicate orders, zero duplicate trade executions.

## Context

Under HTTP timeouts, load-balancer resets, or user double-clicks, clients retry `POST /v1/orders`. Without strict idempotency, a retried order could enter the book twice and execute duplicate trades.

## Decision

1. Require `clientOrderId` on every `POST /v1/orders` request.
2. Compute a canonical SHA-256 **`request_hash`** over normalized immutable order fields (`symbol`, `side`, `orderType`, `priceTicks`, `quantity`).
3. Enforce **`UNIQUE (trader_id, client_order_id)`** in PostgreSQL `orders` table (authoritative race-free guard — never rely on an in-memory map alone).
4. Enforce **`UNIQUE (instrument_id, engine_seq, fill_index)`** on `executions` and **`UNIQUE (instrument_id, engine_seq, event_index)`** on `order_events`. Derive `trade_id` deterministically from `(instrumentId, engineSeq, fillIndex)` and `order_id` from `(traderId, clientOrderId)` (`UUID.nameUUIDFromBytes`, UTF-8) so replays are bit-identical across restarts.
5. Replay semantics:
   - Unknown symbol (`404 INSTRUMENT_NOT_FOUND`) is **never** persisted and consumes no `engineSeq`.
   - Existing accepted row + matching `request_hash` → return original stored order result (`200 OK`, `Idempotent-Replay: true`).
   - Existing persisted `REJECTED` row + matching `request_hash` → return original `ProblemDetail` (`422 Unprocessable Entity`, `Idempotent-Replay: true`).
   - Existing row + **different** `request_hash` → return `409 Conflict` (`IDEMPOTENCY_PAYLOAD_MISMATCH`).
   - Repeated `POST /v1/orders/{orderId}/cancel` returns `409 ORDER_NOT_CANCELABLE` in v1 (clients inspect `GET /v1/orders/{orderId}` after timeouts; cancel idempotency header deferred to v2).
6. Fast pre-check before enqueueing short-circuits obvious retries; if two identical requests race concurrently past the pre-check, the single-writer/DB unique constraint guarantees only one commits and the loser returns the committed winner's response (after hash check).

## Alternatives Considered

| Option | Pros | Cons / Why Rejected for v1 |
| :--- | :--- | :--- |
| **In-memory `ConcurrentHashMap` of keys** | Fast lookup | Lost on restart, cannot survive crashes or multi-instance setups. |
| **Best-effort client deduplication only** | Zero server work | Violates core exchange safety invariant; duplicate trades guaranteed under retries. |
| **Separate `idempotency_keys` table with TTL** | Decouples retention from `orders` | Extra join/table not required in v1 since `orders` already holds `client_order_id` permanently. Consider TTL/archival table if order retention scales massively. |

## Consequences

- **Positive:** Safe client retries even across server restarts and ambiguous network drops; zero silent mutation when a client accidentally reuses an ID with a different price/qty.
- **Negative:** Clients must generate unique `clientOrderId` per distinct order intent; `orders` retains the unique index indefinitely in v1 (bounded by simulator scale).
- **Verification:** Concurrent 8-thread identical-request race test + mutated-payload `409` test + post-restart replay test in `TEST_STRATEGY.md`.
