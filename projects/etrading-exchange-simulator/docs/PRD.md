# Product Requirements Document (PRD)

**Project:** Electronic Trading Exchange Simulator (`etrading-exchange-simulator`)
**Status:** Approved for Milestone 2 (v1.1 — incorporates independent design review resolutions)
**Scope:** Educational backend & distributed-systems engineering simulator (fictional instruments, synthetic data, no real trading).

---

## 1. Problem Statement & Learning Goals

Modern electronic exchanges are demanding case studies in determinism, concurrency control, exact arithmetic, crash recovery, idempotency, and tail-latency measurement. Most toy implementations silently break under concurrent submits, floating-point rounding, duplicate retries, or mid-fill crashes.

This project builds a **correctness-first simulated continuous limit order book exchange** that can be independently implemented, stress-tested, crashed/recovered, benchmarked, and reasoned about end-to-end.

## 2. Explicit Non-Goals (v1)

- **No** connection to real brokers, exchanges, clearinghouses, or live market data.
- **No** cash/margin accounting, credit checks, short-sale rules, or settlement/T+N workflows in v1 (may be a future ADR).
- **No** complex order types in v1: no stop, stop-limit, iceberg, pegged, FOK, post-only, or auction crosses (GTC limit + IOC-style market orders only; TIF extensions deferred to v2).
- **No** self-trade prevention (STP) modes in v1 — explicitly documented as an open extension, with basic deterministic behavior (self-match allowed unless rejected via future policy).
- **No** Kafka, Redis, microservices, FIX 4.4/SBE, or multi-region replication in v1.
- **No** production multi-tenant identity provider / OAuth2 (v1 uses simulated `X-Trader-Id` header strictly for local educational scope, clearly flagged in [SECURITY_THREAT_MODEL.md](./SECURITY_THREAT_MODEL.md)).

## 3. Users / Actors

| Actor | Role |
| :--- | :--- |
| Simulated Trader Client | Submits limit/market orders, cancels own orders, inspects own order status |
| Market Data Observer | Reads public instrument catalog, aggregated order book depth, and public trade tape |
| Operator / Engineer | Observes throughput, rejection counts, and `p50`/`p95`/`p99` latency metrics; triggers replay/recovery tests |
| Synthetic Load Generator | Sends repeatable scripted order bursts for testing and benchmarking |

## 4. Functional Requirements

### 4.1 Instruments (`FR-INST`)
- **FR-INST-1:** System exposes a catalog of fictional tradable instruments (seeded via Flyway migration, e.g., `ACME`, `NOVA`, `KITE`).
- **FR-INST-2:** Each instrument defines `symbol`, `name`, `tickScale` (decimal places, e.g., `2` means `1 tick = 0.01`), `tickSizeTicks` (e.g., `1`), `lotSize` (e.g., `1`), `minPriceTicks`, `maxPriceTicks`, `minQuantity`, `maxQuantity`, and `status` (`ACTIVE`, `HALTED`).
- **FR-INST-3:** Orders for `HALTED` instruments are persisted as `REJECTED` (reason `INSTRUMENT_HALTED`) and return `422`. Orders for **unknown** symbols (`UNKNOWN_INSTRUMENT`) are rejected at the API/service boundary with `404 INSTRUMENT_NOT_FOUND` and are **not** persisted in `orders` (no valid `instrument_id` FK exists).

### 4.2 Order Management (`FR-ORD`)
- **FR-ORD-1:** Support `LIMIT` orders with `side` (`BUY`/`SELL`), `timeInForce` (`GTC` — default and only allowed TIF for `LIMIT` in v1), integer `priceTicks > 0`, integer `quantity > 0`. Resting remainder stays on the book.
- **FR-ORD-2:** Support `MARKET` orders with `side` (`BUY`/`SELL`), `timeInForce` (`IOC` — default and only allowed TIF for `MARKET` in v1), and integer `quantity > 0` (`priceTicks` must be omitted/null). Matches immediately against opposing resting orders up to available liquidity; **any unfilled remainder is immediately canceled** (`NO_LIQUIDITY` if `filledQty == 0`, `UNFILLED_REMAINDER` if `0 < filledQty < originalQty`). A `MARKET` order never rests on the book.
- **FR-ORD-3:** Support order cancellation by `orderId` (scoped to owning `traderId`). Canceling a `NEW` or `PARTIALLY_FILLED` order removes its remaining quantity from the book and transitions it to `CANCELED` (`cancelReason = USER_REQUESTED`). Canceling an already-`FILLED`, `CANCELED`, or `REJECTED` order returns `409 ORDER_NOT_CANCELABLE` without mutating state. No in-place amend/replace exists in v1: cancel-and-resubmit creates a new `orderId`, `clientOrderId`, and `acceptedEngineSeq` (loses FIFO time priority).
- **FR-ORD-4:** Track 5 mutually exclusive order statuses (US spelling): `NEW` (accepted and resting on the book with zero fills), `PARTIALLY_FILLED` (resting with `0 < filled < original`), `FILLED`, `CANCELED`, `REJECTED`. Active/open orders are strictly `status IN ('NEW', 'PARTIALLY_FILLED')` — there is no redundant `OPEN` state. (See state machine in [DOMAIN_MODEL.md](./DOMAIN_MODEL.md).)
- **FR-ORD-5:** Validate all orders before matching: positive quantity, lot/tick alignment, price band bounds, `clientOrderId` format, and active instrument. For **known** instruments, domain validation failures on syntactically valid requests are persisted as `REJECTED` (consuming a per-instrument `engineSeq`, returning `422` with `reasonCode`). Unknown symbols (`404`) and malformed JSON/types (`400`) are **not** persisted.
- **FR-ORD-6:** Require `clientOrderId` (per-trader idempotency key) on order submission. Duplicate `(traderId, clientOrderId)` with identical canonical payload hash returns the original recorded outcome with `Idempotent-Replay: true` (`200 OK` for accepted orders; `422 Unprocessable Entity` for persisted `REJECTED` orders); differing payload returns `409 Conflict`.

### 4.3 Order Book (`FR-BOOK`)
- **FR-BOOK-1:** Maintain separate `BID` (descending price) and `ASK` (ascending price) sides per instrument.
- **FR-BOOK-2:** Aggregate quantity and order count per price level; maintain FIFO queue of resting orders at each level.
- **FR-BOOK-3:** Compute best bid, best ask, and spread (`bestAsk - bestBid`, null if either side empty).
- **FR-BOOK-4:** Expose configurable depth snapshot (default `10`, max `50` levels per side) including the `asOfEngineSeq` watermark used to produce it.

### 4.4 Matching Engine (`FR-MATCH`)
- **FR-MATCH-1:** Match incoming aggressor order strictly by **price-time priority** (best opposing price first, earliest resting `engineSeq` first).
- **FR-MATCH-2:** Execution price is always the **resting (maker) order's price**.
- **FR-MATCH-3:** Support single-fill, multi-level sweeps, partial maker fills, partial taker fills, and full fills atomically per command.
- **FR-MATCH-4:** Update remaining quantity, filled quantity, order status, and book levels consistently in the same command step.
- **FR-MATCH-5:** Assign strictly monotonic per-instrument `engineSeq` numbers to every persisted command (including persisted rejections on known instruments). Derive `tradeId` deterministically from `(instrumentId, engineSeq, fillIndex)` and `orderId` from `(traderId, clientOrderId)` so replay of persisted commands produces bit-identical trades and book state across restarts.

### 4.5 Persistence & Recovery (`FR-PERS`)
- **FR-PERS-1:** Persist `instruments`, `orders`, `executions` (trades), and append-only `order_events` in PostgreSQL.
- **FR-PERS-2:** Record full lifecycle history (`ORDER_ACCEPTED`, `ORDER_REJECTED`, `ORDER_PARTIALLY_FILLED`, `ORDER_FILLED`, `ORDER_CANCELED`, `TRADE_EXECUTED`) ordered by `(instrument_id, engine_seq, event_index)`.
- **FR-PERS-3:** On application startup, deterministically rebuild in-memory order books from persisted state/events (see [ADR-0003](./adr/ADR-0003-event-persistence-and-crash-recovery.md)) before marking readiness `UP`.

### 4.6 API (`FR-API`)
- Submit order, cancel order, retrieve single order (with optional event history), retrieve order book snapshot, retrieve trade history (cursor-paginated), retrieve instrument catalog & details. Exact contracts in [API_SPEC.md](./API_SPEC.md).

### 4.7 Monitoring & Observability (`FR-OBS`)
- **FR-OBS-1:** Emit Micrometer metrics for: order submissions (by instrument, type, outcome), executions/trades count & volume, rejected orders (by reason code), active resting orders, and matching/end-to-end latency histograms (`p50`, `p95`, `p99`).
- **FR-OBS-2:** Emit structured JSON logs carrying `correlationId`, `instrument`, `orderId`, `clientOrderId`, `engineSeq`, and `traderId`.
- **FR-OBS-3:** Expose liveness and readiness probes (readiness stays `DOWN` until book recovery completes).

## 5. Non-Functional Requirements (Initial Engineering Targets)

*These are v1 design targets to be validated by benchmark measurements — not proven claims.*

| Attribute | Initial Target (v1 Single Node, Local Dev Baseline) |
| :--- | :--- |
| Determinism | 100% identical replay output for identical command sequence |
| Financial accuracy | Zero rounding/floating-point errors (exact integer ticks/lots) |
| Core engine throughput (in-memory JMH, no DB) | ≥ 100,000 commands/sec per instrument core |
| End-to-end persisted API throughput (with PostgreSQL) | ≥ 1,000 commands/sec target; measure and report actual |
| Core matching latency (in-memory) | `p99 < 100 µs` target (report actual histogram) |
| End-to-end persisted API latency (local PG) | `p95 < 25 ms`, `p99 < 75 ms` target (report actual) |
| Recovery time | Rebuild 100,000 resting/active events in `< 5 s` target |
| Correctness under crash | Zero duplicate trades, zero lost acknowledged orders |

## 6. Milestone Roadmap

Aligned with the formal 8-milestone delivery roadmap in [PRODUCT_BACKLOG.md](./PRODUCT_BACKLOG.md):

1. **M1 — Project Foundation:** Java 21 Spring Boot + Maven setup, package boundaries, Flyway migrations, Docker Compose, structured logging, correlation IDs, GitHub Actions CI.
2. **M2 — Domain Model:** Immutable value objects, canonical enums, `Instrument` validation, `TickConverter`, `Order` state machine, `Execution` and snapshot records, unit tests.
3. **M3 — Order Book & Matching Engine:** `PriceLevel`, mutable `OrderBook`, `LIMIT`/`MARKET` matching, price-time priority, cancellations, reversible deltas, jqwik property & replay-determinism tests.
4. **M4 — Persistence, Idempotency & Crash Recovery:** Spring JDBC repositories, atomic command transactions, SHA-256 idempotency, single-writer partition manager, startup recovery, Testcontainers IT suite.
5. **M5 — REST API & Error Contracts:** RFC 9457 `ProblemDetail`, `X-Trader-Id` validation, order/cancel/retrieve endpoints, instruments, lock-free book depth, cursor-paginated trade tape, contract/slice tests.
6. **M6 — Trading Simulator Web Interface:** React + TypeScript (strict) + Vite UI with instrument selection, order entry, cancellation, book depth ladder, trade tape, and market statistics.
7. **M7 — Observability & Performance:** Micrometer metrics + Prometheus exposure, isolated JMH benchmarks module, open-loop load testing, tail-latency reports.
8. **M8 — Independent Audit & Release Readiness:** Independent architect/QA/security/performance audit, defect remediation, Go/No-Go release readiness report.

*(Post-v1 extensions — ADR-gated: snapshot compaction, WAL/Aeron, WebSocket feed, simulated risk/balance ledger, Kafka/Redis evaluations.)*
