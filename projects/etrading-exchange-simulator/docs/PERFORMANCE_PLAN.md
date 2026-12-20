# Performance Plan — eTrading Exchange Simulator

**Status:** Proposed (v1.0)
**Rule:** Never claim performance numbers until measured using the reproducible methodology below. All targets here are **initial engineering hypotheses**.

---

## 1. Key Metrics & Observability (Micrometer)

| Metric Name | Type | Tags | Purpose |
| :--- | :--- | :--- | :--- |
| `exchange.orders.submitted` | Counter | `symbol`, `orderType`, `side`, `outcome` (`accepted`, `rejected`, `replay`) | Order throughput & rejection rate |
| `exchange.orders.rejected` | Counter | `symbol`, `reasonCode` | Rejection diagnostics |
| `exchange.executions.count` | Counter | `symbol` | Execution (trade) throughput |
| `exchange.executions.volume` | Counter | `symbol` | Matched synthetic lots |
| `exchange.ingress.rejected` | Counter | `symbol`, `reason` (`queue_full`, `recovering`) | Backpressure visibility |
| `exchange.engine.match.latency` | Timer (Histogram) | `symbol`, `orderType` | Pure in-memory matching time (`p50`, `p95`, `p99`, `p99.9`) |
| `exchange.engine.commit.latency` | Timer (Histogram) | `symbol` | PostgreSQL tx commit time (`p50`, `p95`, `p99`) |
| `exchange.order.e2e.latency` | Timer (Histogram) | `symbol`, `orderType` | HTTP arrival to response ACK (`p50`, `p95`, `p99`) |
| `exchange.queue.depth` | Gauge | `symbol` | Single-writer backlog saturation |
| `exchange.book.resting.orders` | Gauge | `symbol`, `side` | Active resting order count |
| `exchange.recovery.duration` | Timer | `symbol` | Startup rebuild time |

> **Cardinality guard:** Never tag Micrometer metrics with `orderId`, `clientOrderId`, `traderId`, or `correlationId`.

## 2. Two-Tier Benchmark Architecture

### Tier A: Pure Matching Engine (JMH Microbenchmarks)

Separate Maven module (`benchmarks/`) so JMH dependencies never ship in the production artifact.

- **Scenarios:**
  1. `restOnly`: non-crossing `LIMIT` inserts building book depth (1k, 10k, 100k orders).
  2. `singleLevelMatch`: alternating 1-for-1 crossing `LIMIT` orders (steady depth).
  3. `multiLevelSweep`: `MARKET` order sweeping 10 price levels across 50 resting makers.
  4. `cancelHeavy`: 50% insert / 40% cancel / 10% match (realistic exchange mix).
- **Mandatory JMH settings:**
  - `Mode.SampleTime` (for `p50`/`p95`/`p99`/`p99.9`) and `Mode.Throughput`.
  - Minimum `3` forks, `5` warmup iterations (`2s` each), `10` measurement iterations (`2s` each).
  - `-prof gc` to measure bytes allocated per operation (`gc.alloc.rate.norm`).
  - Pass results into `Blackhole` to prevent dead-code elimination.
  - Record exact JDK version, GC flag (G1GC vs. ZGC), CPU model, RAM, and OS.

### Tier B: End-to-End Persisted Load Test (Spring Boot + PostgreSQL)

- **Workloads:**
  1. Single hot instrument (`ACME`) — measures single-writer + PG commit ceiling.
  2. 4 balanced instruments (`ACME`, `NOVA`, `KITE`, `APEX`) — measures partition parallelism.
  3. Skewed burst (80% traffic on `ACME`, 20% others) — reveals head-of-line saturation & queue backpressure.
  4. Read-heavy mix (10% writes, 90% book snapshot reads) — verifies lock-free `AtomicReference` reads stay unaffected by write latency.
- **Load generation hygiene:**
  - Prefer **open-loop** fixed-rate arrival pacing (to avoid coordinated omission hiding tail latency stalls).
  - Warm up JIT + HikariCP pool + PostgreSQL buffer cache before capturing steady-state windows.
  - Capture PostgreSQL `pg_stat_statements`, lock waits, checkpoint/WAL rate, HikariCP pending/active connection gauges (`F-10`: watch for read bursts starving writer commits), and JVM GC logs (`-Xlog:gc*:file=gc.log:time,uptime,level,tags`).

## 3. Initial Targets (To Validate in Milestone 4)

| Benchmark | Target Metric | Action Trigger if Missed |
| :--- | :--- | :--- |
| JMH `singleLevelMatch` | `≥ 100k ops/s`, `p99 < 100 µs` | Profile with JFR / async-profiler; check `TreeMap` boxing & `ArrayDeque` allocations |
| E2E persisted (`ACME`, local PG) | `≥ 1k orders/s`, `p95 < 25 ms`, `p99 < 75 ms` | Inspect tx commit duration, `synchronous_commit` vs. batching, index write amp, HikariCP wait |
| Book snapshot read (`GET`) | `p99 < 5 ms` under write load | Verify zero DB calls on read path and snapshot build allocation cost |
| Startup recovery (100k open orders) | `< 5 s` | Profile JDBC fetch size, index scan plan, and `OrderBook` insertion cost |

## 4. Reporting Template for Every Benchmark Run

Record inside `docs/benchmarks/YYYY-MM-DD-<label>.md` once implemented:
1. Git commit SHA & dirty status.
2. Hardware, OS, JDK, GC flags, PostgreSQL version & key config.
3. Exact command line invoked.
4. Table of `throughput`, `p50`, `p95`, `p99`, `p99.9`, `error rate`, `gc.alloc.rate.norm`, max GC pause.
5. Profiling conclusion (top bottleneck) — only optimize one factor per iteration.
