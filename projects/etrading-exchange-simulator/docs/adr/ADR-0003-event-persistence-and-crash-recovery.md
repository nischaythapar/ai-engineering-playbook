# ADR-0003: Single-Transaction PostgreSQL Persistence and Deterministic Recovery

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Zero dual-writes, ACID crash safety, simple operational footprint, provable consistency between book, orders, and executions.

## Context

The exchange maintains mutable in-memory order books for fast deterministic matching, plus durable PostgreSQL records for orders, executions, instruments, and append-only event history. Updating memory and DB separately creates divergence risks on crash, DB rollback, or socket timeout.

## Decision

For each command processed by an instrument's single-writer thread:
1. Compute a **reversible staged state delta** (do not permanently publish live snapshot yet).
2. Execute **one single ACID PostgreSQL transaction** inserting/updating the taker order, affected maker orders, `executions`, append-only `order_events`, and `instruments.last_engine_seq`.
3. Only after `COMMIT` returns, finalize the in-memory delta and publish the immutable `OrderBookSnapshot`.
4. On definitive rollback failure, revert the in-memory delta. On **ambiguous** commit errors (e.g., connection drop mid-commit), mark the partition `RECOVERING` and rebuild strictly from PostgreSQL before accepting new writes.
5. On startup, keep readiness `DOWN` until each instrument rebuilds its book from active persisted orders (`status IN ('NEW','PARTIALLY_FILLED')` ordered by immutable `accepted_engine_seq`) and `last_engine_seq`. Partial-fill updates must **never** alter `accepted_engine_seq`, and `order_events.payload_json` includes `"schemaVersion": 1`.
6. Persisted rejections on known instruments consume a monotonic per-instrument `engineSeq`; unknown symbols (`404`) are never persisted and consume no `engineSeq`.

## Alternatives Considered

| Option | Pros | Cons / Why Rejected for v1 |
| :--- | :--- | :--- |
| **Async write-behind to PostgreSQL** | Lower API latency | **High risk of data loss** on crash after ACK, violates educational goal of strict acknowledged durability. |
| **Custom append-only WAL file / Aeron / EventStore** | Ultra-low `p99` latency, sub-ms durable commit | Significant engineering complexity (fsync, truncation, corruption checksums, backup) premature for v1. Evaluate after baseline measurements. |
| **Full event-log replay on every startup** | Exercises event journal constantly | Slower startup once millions of historical events accumulate; retained as a verification mode and integration test while fast startup reads active open orders. |

## Consequences

- **Positive:** Eliminates dual-writes; guarantees DB constraints protect persisted invariants; unambiguous crash recovery using battle-tested PostgreSQL ACID durability.
- **Negative:** Throughput and `p99` latency per instrument are bound by synchronous PostgreSQL transaction commit (fsync/RTT). Acceptable for v1 single-node simulator; documented explicitly in `PERFORMANCE_PLAN.md`.
- **Verification:** Forced-rollback test, ambiguous-commit reload test, context restart test, and full event-log replay equivalence test against Testcontainers PostgreSQL.
