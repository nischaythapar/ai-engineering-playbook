# ADR-0001: Single-Writer Per-Instrument Matching Architecture

- **Status:** Proposed
- **Date:** 2026-12-20
- **Decision Drivers:** Deterministic price-time priority, zero race conditions, auditability, simple concurrency reasoning, bounded backpressure.

## Context

Multiple HTTP client threads will submit, modify (cancel), and query orders concurrently for the same instrument. Matching an incoming order involves a multi-step atomic mutation across opposing price levels, FIFO queues, resting order remainders, order index lookup, monotonic `engineSeq`, trades, and event history.

## Decision

Partition commands by `instrumentId`. Each instrument owns a **bounded command queue** (`ArrayBlockingQueue`) drained sequentially by **exactly one dedicated platform writer thread** that owns all mutable state of that instrument's `OrderBook`. Read-only book snapshots are published as immutable records via `AtomicReference<OrderBookSnapshot>`.

## Alternatives Considered

| Option | Pros | Cons / Why Rejected for v1 |
| :--- | :--- | :--- |
| **Concurrent collections (`ConcurrentSkipListMap` + `ConcurrentHashMap`)** | Looks "thread-safe" out of the box | **Incorrect exchange semantics.** Does not make cross-map match + pop + partial-fill + seq assignment atomic. Creates phantom fills, non-deterministic ordering, and subtle visibility bugs. |
| **Pessimistic DB locking (`SELECT ... FOR UPDATE`) per order** | Survives multi-node deployment easily | High lock contention and latency on hot price levels; matching algorithm leaks into SQL; deadlocks easily across multi-level sweeps. |
| **Coarse-grained `ReentrantLock` per instrument** | Simple mental model | Acceptable fallback, but HTTP threads still block on lock acquisition and risk priority inversion/unbounded waiter buildup compared to an explicit bounded queue + writer loop. |
| **LMAX Disruptor / busy-spin ring buffer** | Ultra-low latency, zero-alloc potential | Extra dependency and CPU-core pinning overhead premature for v1 where PostgreSQL commit dominates latency. Revisit via ADR after JMH/E2E benchmarks. |

## Consequences

- **Positive:** Eliminates intra-instrument race conditions by construction; guarantees deterministic `engineSeq` ordering; isolates hot instruments from cold ones; clean backpressure via bounded queues (`429`).
- **Negative:** Single-writer thread throughput caps one single instrument's max rate (acceptable for v1; multiple instruments scale across cores). Single-node process owns an instrument — multi-node active/passive failover requires leader election/raft in a future phase.
- **Verification:** Concurrency harness (16 threads crossing + cancel races) and jqwik replay-determinism tests.
