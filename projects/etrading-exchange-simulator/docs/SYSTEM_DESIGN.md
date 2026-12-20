# System Design — eTrading Exchange Simulator

**Status:** Approved for Milestone 2 (v1.1 — incorporates independent design review resolutions)
**Related ADRs:** [ADR-0001](./adr/ADR-0001-single-writer-per-instrument-matching.md), [ADR-0002](./adr/ADR-0002-integer-tick-and-lot-arithmetic.md), [ADR-0003](./adr/ADR-0003-event-persistence-and-crash-recovery.md), [ADR-0004](./adr/ADR-0004-defer-kafka-redis-microservices.md), [ADR-0005](./adr/ADR-0005-idempotency-and-duplicate-execution-prevention.md)

---

## 1. High-Level Architecture (Modular Monolith)

```mermaid
flowchart LR
    Client["HTTP Client / UI / Load Gen"] --> API["REST API Layer\n(Validation, CorrelationId, Auth Header)"]
    API --> Coord["Ingress & Idempotency Coordinator\n(Pre-check + Per-Instrument Queue)"]
    Coord --> W1["Instrument Writer: ACME\n(Single Thread + Pure Java Book)"]
    Coord --> W2["Instrument Writer: NOVA\n(Single Thread + Pure Java Book)"]
    W1 --> Store["PostgreSQL Transaction Writer\n(Orders, Executions, Events, Watermark)"]
    W2 --> Store
    Store -. "ACK after COMMIT" .-> API
    ReadAPI["Read Query Service\n(Book Snapshot / Orders / Trades)"] --> BookView["Immutable Depth Snapshot\n(AtomicReference)"]
    ReadAPI --> PGRead["PostgreSQL Read Queries"]
    W1 -. "publish immutable snapshot" .-> BookView
    Obs["Micrometer Metrics + JSON Logs"]
    W1 -.-> Obs
    API -.-> Obs
```

### Module Boundaries (Single Maven Project + Optional JMH Module)

| Package | Responsibility | Allowed Dependencies |
| :--- | :--- | :--- |
| `domain` | Immutable value objects (`Symbol`, `OrderId`, `TradeId`, `PriceTicks`, `Quantity`), enums (`OrderSide`, `OrderType`, `TimeInForce`, `OrderStatus`, `RejectReason`, `CancelReason`, `EventType`), `Instrument`, `Execution`, snapshots, and `Order` (owns legal state-transition methods; no public setters) | Pure JDK only |
| `engine` | Mutable single-writer `PriceLevel` and `OrderBook`, `MatchingEngine`, command/event records, deterministic replay, reversible deltas | `domain` + pure JDK only |
| `persistence` | Flyway SQL, Spring JDBC repositories, atomic commit writer (never updates `accepted_engine_seq`), startup loader | `domain`, `engine`, Spring/PG |
| `service` | Single-writer `InstrumentPartitionManager`, bounded queues, idempotency lookup, unknown-symbol `404` guard, read query facade | `domain`, `engine`, `persistence` |
| `api` | REST controllers, request/response DTOs, Bean Validation, `@RestControllerAdvice` (`ProblemDetail`) | `service`, `domain`, Spring Web |
| `observability` | Micrometer timers/counters, structured MDC logging, recovery readiness health indicator | Spring Actuator / Micrometer |

> **Critical boundary (`F-05`):** `domain` and `engine` contain **zero** Spring, JPA/JDBC, or Jackson annotations (enforced by `ArchitectureBoundaryTest`).

### Connection Pool Sizing & Instrument Isolation (`F-10`)

Each instrument partition runs an independent single-writer thread with zero shared mutable book state. However, synchronous PostgreSQL commits share the HikariCP pool with HTTP read queries (`GET /orders/{id}`, `GET /trades`). Ensure `maximum-pool-size >= instrumentWriterCount + readQueryConcurrencyBudget` and configure short connection/statement timeouts so a read burst cannot starve writer commits across instruments. (Evaluate splitting dedicated read vs. write `DataSource` pools if Milestone 7 load testing measures contention.)

---

## 2. Write Path (Submit / Cancel Order)

```mermaid
sequenceDiagram
    participant C as Client
    participant A as REST Controller
    participant I as Idempotency Check
    participant W as Single-Writer Thread (Instrument)
    participant E as MatchingEngine (In-Memory)
    participant DB as PostgreSQL

    C->>A: POST /v1/orders (clientOrderId)
    A->>A: Syntactic validation + attach correlationId
    A->>I: Check existing (traderId, clientOrderId)
    alt Already committed (same payload)
        I-->>A: Return stored OrderResponse (replay=true)
        A-->>C: 200/201 Stored Result
    else Already committed (different payload)
        I-->>A: Payload mismatch
        A-->>C: 409 Conflict
    else New command
        I->>W: Enqueue command onto bounded per-instrument queue
        W->>E: Stage copy/delta: compute seq, fills, order mutations, events
        W->>DB: Single ACID tx: insert/update order, trades, events, idempotency key
        alt DB COMMIT succeeds
            DB-->>W: Committed
            W->>E: Commit staged state to live book + publish immutable snapshot
            W-->>A: CommandResult
            A-->>C: 201 Created (Order + Fills)
        else DB COMMIT fails (constraint/connection/crash)
            DB-->>W: Rolled back / unknown
            W->>E: Discard staged state (or reload from DB on uncertain outcome)
            W-->>A: Error / 503 Retryable
            A-->>C: 500/503 (client retries with same clientOrderId)
        end
    end
```

### Why Commit-Before-Live-Mutation (or Rollback-on-Failure)?

If the in-memory book were mutated permanently *before* PostgreSQL committed and the transaction failed, memory and DB would silently diverge (phantom resting orders or ghost fills). In v1, each single-writer thread:

1. Applies the command against a **reversible/staged state delta** (recording removed resting orders, mutated remaining quantities, newly inserted order, and `prevEngineSeq`).
2. Commits the **entire command result** (order row, updated maker orders, trade rows, append-only `order_events`, idempotency fingerprint, instrument `last_engine_seq`) in **one single PostgreSQL transaction**.
3. Only finalizes the in-memory delta and publishes the immutable book snapshot **after `COMMIT` returns**.
4. If the DB call throws a definitive rollback error, reverts the in-memory delta cleanly.
5. If the DB call throws an **ambiguous** outcome (e.g., socket timeout after server commit), marks the instrument partition `RECOVERING`, stops accepting new writes for that instrument, and **rebuilds its book strictly from PostgreSQL** before resuming (or fails readiness).

---

## 3. Read Path

- **Order book depth (`GET /v1/instruments/{symbol}/order-book`):** Reads a lock-free `AtomicReference<OrderBookSnapshot>` published by the single-writer thread after each committed command. Never touches the mutable book directly and never hits PostgreSQL on the hot read path.
- **Order detail (`GET /v1/orders/{orderId}`):** Reads authoritative persisted state from PostgreSQL (optionally including `order_events`).
- **Trade history (`GET /v1/instruments/{symbol}/trades`):** Cursor-paginated query against `executions` ordered by `engine_seq DESC, fill_index DESC` (or `ASC` — documented in `API_SPEC.md`).
- **Instruments (`GET /v1/instruments`):** Read from PostgreSQL (small static table, safe to cache in memory with reload on admin status change).

---

## 4. Deep Dive: The 10 Core Architectural Challenges

| # | Challenge | v1 Solution | Trade-Off & Alternative |
| :- | :--- | :--- | :--- |
| 1 | **Deterministic price-time priority** | Bids stored in `TreeMap<Long, ArrayDeque<RestingOrder>>` (reverse order), asks in ascending `TreeMap`. Each incoming/resting order gets a strictly monotonic `engineSeq` on the single-writer thread. Execution price is always maker price. | `TreeMap` gives `O(log P)` level lookup and tiny code surface. Custom primitive arrays / Intrusive linked lists + price-indexed ring buffer can reduce allocations later (only if JMH proves `TreeMap` is the bottleneck). |
| 2 | **Concurrent order submissions** | HTTP threads never touch the book. Commands are partitioned by `instrumentId` into bounded `ArrayBlockingQueue`s drained by exactly **one dedicated platform thread per instrument** (or one shared event loop if instrument count is huge). | Virtual threads handle HTTP ingress cleanly; platform single-writer threads guarantee zero lock contention on book structures and predictable ordering. Bounded queues enforce backpressure (`429`/`503` when full) instead of OOM. |
| 3 | **Preventing race conditions in matching** | Complete thread confinement: **only** the instrument's writer thread reads/writes mutable book structures (`bids`, `asks`, `orderIndex`). Readers see immutable snapshots via `AtomicReference`. | Concurrent collections (`ConcurrentSkipListMap` + `ConcurrentHashMap`) **fail** exchange semantics because match + remove + partial-fill update + trade creation is a multi-object atomic transition. Fine-grained locking invites deadlocks and non-deterministic ordering. |
| 4 | **Duplicate requests & idempotency** | Client sends required `clientOrderId`. PostgreSQL enforces `UNIQUE (trader_id, client_order_id)` storing `request_hash` (canonical SHA-256 of command payload). Same key + same hash → return stored outcome (`200` accepted / `422` persisted rejection) with `Idempotent-Replay: true`; different hash → `409 Conflict`. Unknown symbols (`404`) are never persisted. | Fast pre-check avoids enqueueing obvious retries; DB unique constraint is the authoritative race-free guard when two identical requests arrive simultaneously. See [ADR-0005](./adr/ADR-0005-idempotency-and-duplicate-execution-prevention.md). |
| 5 | **Crash recovery** | Every accepted/executed command (and persisted rejection on a known instrument) is durably committed in PostgreSQL **before** returning ACK. On startup, readiness remains `DOWN` while each instrument rebuilds from `orders` (`status IN ('NEW','PARTIALLY_FILLED')` ordered by immutable `accepted_engine_seq`) + `last_engine_seq`. | DB-backed synchronous commit limits peak throughput vs. memory-mapped WAL/Aeron/Raft, but delivers rock-solid ACID durability with zero extra infrastructure in v1. See [ADR-0003](./adr/ADR-0003-event-persistence-and-crash-recovery.md). |
| 6 | **Preventing duplicate trade executions** | Single-writer guarantees an order is matched once; `tradeId` is derived deterministically from `(instrumentId, engineSeq, fillIndex)` and `orderId` from `(traderId, clientOrderId)`. DB enforces `UNIQUE (instrument_id, engine_seq, fill_index)` on `executions` and `UNIQUE (instrument_id, engine_seq, event_index)` on `order_events`. Staged delta ensures rolled-back commands leave zero memory ghosts. | Ambiguous commit timeouts trigger forced reload from DB rather than blind retry of in-memory matching. |
| 7 | **Safe event persistence** | Dual-write is **eliminated** in v1: orders, maker updates (never mutating `accepted_engine_seq`), executions, `order_events` (including `"schemaVersion": 1` in `payload_json`), and `instruments.last_engine_seq` commit in **one PostgreSQL transaction**. | When external downstream consumers (Kafka/WebSocket) are later added, read from `order_events` via the **transactional outbox** pattern rather than publishing directly inside the matching transaction. |
| 8 | **Benchmarking matching performance** | Separate **two** benchmarks: (a) pure-Java **JMH** suite (`engine` module, zero DB/HTTP) measuring `ops/s`, allocation rate (`-prof gc`), and latency percentiles; (b) end-to-end load test against running Spring Boot + PostgreSQL recording `p50`/`p95`/`p99` + DB stats. | Prevents confusing HTTP/PostgreSQL RTT with matching-engine algorithm speed. See [PERFORMANCE_PLAN.md](./PERFORMANCE_PLAN.md). |
| 9 | **Testing partial executions** | Explicit unit tests for every fill shape (1 maker partial, 1 taker partial, multi-level sweep, market order exhausted, cancel after partial fill) + **jqwik** property-based tests generating random sequences of limits, markets, and cancels and asserting invariants after every single step. | Catches subtle off-by-one remainders, empty-level cleanup bugs, and FIFO ordering regressions immediately. See [TEST_STRATEGY.md](./TEST_STRATEGY.md). |
| 10 | **Order book / order / execution consistency** | Atomic DB tx + reversible in-memory delta + periodic consistency verifier (test/debug tool that reconstructs the book from DB `order_events` and asserts exact equality with live in-memory book and `orders` table). | Also enforces `CHECK` constraints in PostgreSQL (`filled_qty + remaining_qty + canceled_qty = original_qty`). |

---

## 5. Failure & Edge-Case Analysis

| Scenario | Behavior |
| :--- | :--- |
| Two identical `POST /v1/orders` arrive concurrently | Both may pass pre-check; first commits `UNIQUE(trader_id, client_order_id)`, second hits unique violation inside writer or tx, loads committed result, verifies identical `request_hash`, returns original response (no duplicate fill). |
| Cancel arrives while order is partially filled | Both commands serialize through the same instrument writer queue. If cancel runs after fill, only `remainingQty` is removed and status becomes `CANCELED`. If fill completes the order first, cancel returns `409 ORDER_NOT_CANCELABLE`. |
| Bounded command queue full under burst | Reject ingress immediately with `429 Too Many Requests` or `503 Service Unavailable` + `Retry-After` header and increment `exchange.ingress.rejected{reason=queue_full}`. Never drop silently or grow unbounded heap. |
| DB connection drops mid-commit (ambiguous) | Instrument partition enters `RECOVERING` state (rejecting writes with `503`), reloads authoritative state from PostgreSQL, verifies `last_engine_seq`, publishes fresh snapshot, resumes `ACTIVE`. |
| Order book restart with 100k events | Startup loader rebuilds book before readiness returns `UP`. For v1, loading active open orders sorted by `accepted_engine_seq` is `O(openOrders log P)`; full event-log replay mode is available as a consistency-audit command/test. |
| Malformed/negative price or quantity | Rejected at API validation layer (`400 Bad Request`) before touching the writer queue or database. |
| Graceful shutdown (`SIGTERM`) | Stop accepting new HTTP writes → drain already-enqueued commands up to configurable timeout → flush/close writer threads cleanly → close DB pool. Un-dequeued commands were never ACKed so clients can safely retry. |

---

## 6. Deferred Architectural Extensions (Evaluate Later via ADR)

- **Write-ahead log / Aeron / LMAX Disruptor:** When synchronous PostgreSQL commit becomes the proven latency ceiling (target `p99 < 1 ms` end-to-end).
- **Periodic DB/event snapshots:** When full event replay exceeds startup recovery budget.
- **Kafka transactional outbox:** When downstream analytics, surveillance, or market-data fan-out services need decoupled consumption.
- **Redis cache:** Only if multi-node read scaling cannot be satisfied by local snapshots + PostgreSQL read replicas.
- **WebSocket market data feed:** Incremental L2 deltas (`asOfEngineSeq` + gap detection + snapshot resync).
