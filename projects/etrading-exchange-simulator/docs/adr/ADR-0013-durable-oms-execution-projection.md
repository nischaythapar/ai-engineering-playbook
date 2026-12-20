# ADR-0013: Durable OMS Execution Projection and Idempotent Allocation Rollup

- **Status:** Accepted (with conditions)
- **Date:** 2026-12-20
- **Decision Drivers:** Zero lost fills across crashes, zero double-counted executions, zero blocking of the single-writer matching thread, reconcilable parent/child quantities.

## Context

`CommandPersistenceService.commitSubmit()` commits exchange `orders`, `executions`, `order_events`, and `instruments.last_engine_seq` inside one ACID transaction (`ADR-0003`). Coupling institutional `parent_orders` / `child_orders` updates directly into the matching-engine transaction would pollute the pure-JDK engine boundary and increase lock contention on the single-writer thread. Conversely, relying solely on an in-memory post-commit listener risks silently losing fills if the JVM crashes after exchange `COMMIT`.

## Decision

1. **Separate OMS transaction & durable source cursor:**
   - Keep `CommandPersistenceService` (`ADR-0003`) **unchanged**.
   - Maintain a durable per-instrument projection watermark table **`oms_projection_state`** (`instrument_id`, `last_projected_engine_seq`, `last_projected_fill_index`, `updated_at`).
   - Run an **`OmsExecutionProjector`** strictly outside `InstrumentPartition`'s writer thread. It reads committed `executions` strictly after `(last_projected_engine_seq, last_projected_fill_index)` ordered by **`(engine_seq ASC, fill_index ASC)`** and linked to institutional `child_orders`.
2. **Transactional allocation persistence & cursor advancement:**
   - Inside **one single OMS PostgreSQL transaction** per batch:
     1. Insert `oms_execution_allocations` rows protected by **`UNIQUE (execution_id, child_order_id)`** (`ON CONFLICT DO NOTHING` / idempotent guard).
     2. Recompute affected `child_orders` and `parent_orders` rollups (`filled_qty`, `remaining_qty`, `canceled_qty`, integer/BigInt notional `SUM(price_ticks * filled_qty)`) strictly from `oms_execution_allocations` — **never** via blind incremental `+=`.
     3. Advance `oms_projection_state` watermark atomically in the **same transaction**.
3. **Eager wake-up is optimisation only:**
   - After `VenueGateway` receives a fill response, signal the projector to wake up immediately for low UI latency.
   - Correctness **never** depends on the eager wake-up: a scheduled poll and **startup reconciliation pass** catch any fills missed due to crashes, restarts, or transient errors.
4. **Concurrency & recovery semantics:**
   - Lock `oms_projection_state` row (`SELECT ... FOR UPDATE SKIP LOCKED` or single projector executor) so two projection passes never race backwards on the watermark.
   - Lock affected `parent_orders` rows in deterministic ascending UUID order to prevent deadlocks during multi-child sweeps.
   - Provide a read-only reconciliation query verifying `parent.filled_qty == SUM(oms_execution_allocations.filled_qty) == SUM(linked executions.quantity)` and reporting any discrepancy.

## Consequences

- **Positive:** Survives crashes immediately after exchange `COMMIT`; immune to duplicate replay; zero matching-thread latency penalty; deterministic reconciliation.
- **Negative:** Parent/child blotter reflects fills with tiny asynchronous lag (milliseconds via wake-up trigger, bounded by poll interval on fallback).
