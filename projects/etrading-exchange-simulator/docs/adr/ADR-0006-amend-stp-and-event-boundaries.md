# ADR-0006: Defer Amend/Replace, Minimum Self-Trade Prevention, and Separate OMS Event Schemas

- **Status:** Accepted (with modification)
- **Date:** 2026-12-20
- **Decision Drivers:** Preserve `accepted_engine_seq` immutability (`ADR-0003`), prevent unintended self-matching in automated execution, keep exchange-engine events pure and backward-compatible.

## Context

Institutional workflows require clear policies for: (1) order amendment/replacement, (2) self-trade prevention (STP) when automated execution enters a shared multi-organisation book, and (3) whether to alter `order_events` `ORDER_ACCEPTED` (`schemaVersion: 1`).

## Decision

1. **Amend / Replace deferred until after `TWAP`:**
   - Do not modify resting venue orders in place; `accepted_engine_seq` remains strictly immutable (`ADR-0003`).
   - Initial institutional workflow uses **Cancel + New Child Slice**, preserving full auditability, parent/child quantity conservation, and deterministic lifecycle semantics.
2. **Minimum Self-Trade Prevention (STP) required before automated execution:**
   - Before enabling automated execution (`TWAP` / `VWAP` / `POV`) in the shared institutional market, enforce a minimum STP policy preventing unintended self-matching across the same **`(owning_org_id, trading_account_id)`** boundary (default action: **cancel-newest / block crossing child slice** before or at submission, emitting an auditable event).
   - Advanced venue-level STP modes (cancel-resting, cancel-both, decrement-and-cancel) may be deferred to a later ADR.
3. **Separate exchange and OMS event schemas:**
   - **Keep existing `order_events` `ORDER_ACCEPTED` at `schemaVersion: 1` unchanged.** Do not duplicate authoritative exchange events into OMS tables or pollute pure-JDK engine events with institutional fields.
   - Model institutional lifecycles in **dedicated, separate append-only tables**:
     - `parent_order_events` — parent creation, routing, pause/stop, cancellation, completion.
     - `child_order_events` — child slicing, risk approval/rejection, `SUBMIT_UNKNOWN`, venue ack/cancel/reject.
     - `broker_order_events` — broker acceptance, rejection, desk handoff.
     - `oms_execution_allocations` — immutable link to authoritative `executions.trade_id`.

## Consequences

- **Positive:** Zero migration risk to `V1`–`V6` `order_events`; deterministic FIFO preserved; automated algos cannot accidentally wash-trade within the same account.
- **Negative:** Users wanting in-place size reductions with priority preservation must wait for the post-`TWAP` Amend ADR.
