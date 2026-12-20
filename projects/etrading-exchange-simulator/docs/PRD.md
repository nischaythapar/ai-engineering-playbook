# Product Requirements Document (PRD)

**Project:** Electronic Trading Exchange Simulator (`etrading-exchange-simulator`)
**Status:** Proposed (v1.0 Specification)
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
- **FR-INST-3:** Orders for unknown or `HALTED` instruments are rejected deterministically with explicit reason codes.

### 4.2 Order Management (`FR-ORD`)
- **FR-ORD-1:** Support `LIMIT` orders with `side` (`BUY`/`SELL`), integer `priceTicks > 0`, integer `quantity > 0`. Resting remainder stays on the book (Good-Til-Canceled semantics for v1).
- **FR-ORD-2:** Support `MARKET` orders with `side` (`BUY`/`SELL`) and integer `quantity > 0` (`priceTicks` must be omitted/null). Matches immediately against opposing resting orders up to available liquidity; **any unfilled remainder is immediately canceled** (IOC/unfilled-remainder-cancel semantics — never rests on the book).
- **FR-ORD-3:** Support order cancellation by `orderId` (scoped to owning `traderId`). Canceling an open or partially filled order removes its remaining quantity from the book and transitions it to `CANCELED`. Canceling an already-`FILLED`, `CANCELED`, or `REJECTED` order returns a deterministic conflict (`409`) without mutating state.
- **FR-ORD-4:** Track order statuses: `NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`. (See state machine in [DOMAIN_MODEL.md](./DOMAIN_MODEL.md).)
- **FR-ORD-5:** Validate all orders before matching: positive quantity, lot/tick alignment, price band bounds, `clientOrderId` format, and active instrument. Invalid domain orders are persisted as `REJECTED` (with reason code) only when syntactically valid and idempotency-scoped; malformed JSON/types return `400` without persisting.
- **FR-ORD-6:** Require `clientOrderId` (per-trader idempotency key) on order submission. Duplicate `(traderId, clientOrderId)` with identical payload returns the original recorded outcome; differing payload returns `409 Conflict`.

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
- **FR-MATCH-5:** Assign strictly monotonic per-instrument `engineSeq` numbers so replay of persisted accepted commands produces bit-identical trades and book state.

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

1. **M1 — Pure Java Matching Core:** Domain types, invariants, order book, FIFO matcher, unit tests + jqwik property tests.
2. **M2 — Persistence & Recovery:** Flyway schema, single-writer per-instrument command coordinator, atomic PostgreSQL commit before ACK, deterministic startup rebuild, Testcontainers tests.
3. **M3 — REST API & Observability:** Controllers, validation, `ProblemDetail`, idempotency, cursor pagination, Micrometer histograms, structured logs, readiness gate.
4. **M4 — Benchmarks & Stress Testing:** JMH module, concurrency harness, crash/restart replay test, `PERFORMANCE_PLAN.md` baseline report.
5. **M5 — React/TypeScript UI:** Minimal synthetic dashboard (instrument picker, order entry, depth ladder, trade tape, latency panel).
6. **M6 — Future Extensions (ADR-gated):** Snapshot compaction, Aeron/WAL journal, market-data WebSocket push, simulated risk/balance ledger, Kafka/Redis evaluations.
