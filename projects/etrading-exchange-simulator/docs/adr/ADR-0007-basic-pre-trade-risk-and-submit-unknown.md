# ADR-0007: Basic Synchronous Pre-Trade Risk Gate and `SUBMIT_UNKNOWN` Ambiguity Policy

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Institutional safety prior to DMA routing, overflow-safe financial arithmetic (`ADR-0002`), deterministic recovery from broker-to-exchange timeouts (`ADR-0005`).

## Context

Institutional orders routed directly (DMA) or via a broker (`Apex`) must not reach the single-writer matching engine without basic pre-trade checks. In addition, if a broker-to-exchange submission times out after an unknown outcome, blindly retrying with a new `clientOrderId` creates duplicate-execution risk.

## Decision

1. **Mandatory synchronous pre-trade risk gate before DMA routing:**
   - Run strictly **outside** `InstrumentPartition`'s single-writer thread, immediately before `VenueGateway` submits any child order.
   - Initial mandatory controls (all integer/overflow-safe via `Math.multiplyExact`):
     1. **Organisation & trader entitlements** (active org, desk, role, non-trading `ADMIN`).
     2. **Trading account authorisation** (account belongs to `owning_org_id` and is active).
     3. **Instrument trading status** (`ACTIVE`; `HALTED` rejects immediately).
     4. **Maximum order quantity** (`child.qty <= limit.max_order_qty`).
     5. **Maximum order notional** (`price_ticks * qty <= limit.max_order_notional_ticks`, using opposing BBO reference for `MARKET` orders).
     6. **Price collars** (`LIMIT` price within `±N bps` of reference price when a reference exists).
     7. **Kill switch** (active org/desk/account/trader kill switch blocks new orders while **still permitting cancellations**).
   - Every rejection is persisted as an auditable `risk_breach_events` record and never enters the matching engine.
   - Advanced portfolio/credit/margin netting is deferred to a later phase.
2. **Explicit `SUBMIT_UNKNOWN` state for broker-to-exchange ambiguity:**
   - Every child order persists a **durable, deterministic `client_order_id`** before leaving the OMS/EMS.
   - On ambiguous timeout/transport failure during broker-to-exchange submission, transition the child order to **`SUBMIT_UNKNOWN`** (never `REJECTED`).
   - **Never blindly retry with a new `client_order_id`.**
   - Reconcile exclusively via the **original `client_order_id`** against `ExchangeService` / `orders` (`ADR-0005`), resolving atomically to the actual venue state (`NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`, or safe re-submit if absent) with an append-only audit event.
   - On process restart, a startup sweep locates all `SUBMIT_UNKNOWN` child orders and resolves them before enabling automated algo release.

## Consequences

- **Positive:** Blocks fat-finger and unauthorized orders before they touch the book; eliminates duplicate child orders under ambiguous timeouts and restarts.
- **Negative:** Adds one lightweight pre-trade DB/cache check outside the matching writer thread (acceptable under simulator latency goals).
