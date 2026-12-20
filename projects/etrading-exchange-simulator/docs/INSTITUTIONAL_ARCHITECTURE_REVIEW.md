# Meridian Institutional eTrading Lab — Independent Architecture Review & Decision Preparation

> **Status:** `REVIEW & DECISION PACK` — **No production code, Flyway migrations, API contracts, approved ADRs, or backlog statuses were modified.**  
> **Reviewed Document:** [INSTITUTIONAL_IMPLEMENTATION_BLUEPRINT.md](./INSTITUTIONAL_IMPLEMENTATION_BLUEPRINT.md)  
> **Evidence Tagging Convention:** Every material statement is tagged as **`[VERIFIED]`** (checked directly against source, migration, ADR, or live DB), **`[PROPOSED]`** (recommended design), or **`[ASSUMPTION]`** (requires explicit human confirmation).

---

## 1. Executive Review Findings (Severity-Ranked)

Overall verdict on `INSTITUTIONAL_IMPLEMENTATION_BLUEPRINT.md`: **Sound directional architecture (`APPROVE WITH CHANGES` before coding).** Keeping the single-writer matching engine unchanged behind new OMS/EMS contexts is the right call under `ADR-0001`–`ADR-0005`. However, **six concrete architectural issues** must be resolved before writing `V7+` migrations:

| ID | Severity | Finding | Why It Matters |
| :--- | :---: | :--- | :--- |
| **AR-01** | **High** | **Blueprint's `ADR-0014` overlooks orphaned legacy orders (`trader-alpha`, `trader-beta`)** | Live DB holds **91 orders**: `demo-trader-1` (`47`), `trader-alpha` (`42`), `trader-beta` (`2`). Only `demo-trader-1` maps to an `app_users` row (`ops-trader`). Silently assigning `ops-admin` → `ORG-EX-CORE` or `ops-trader` → `ORG-AM-NORTH` risks mis-scoping historical orders or granting accidental cross-org visibility. |
| **AR-02** | **High** | **`ADR-0013` leaves a post-commit gap between exchange fill commit and OMS allocation rollup** | `CommandPersistenceService.commitSubmit()` commits `executions` synchronously inside the matching tx (`ADR-0003`), **not** `oms_execution_allocations`. If the process crashes *after* exchange `COMMIT` and *before* an async post-commit rollup runs, parent/child statuses lag permanently unless driven by a durable outbox/cursor scanner + startup reconciliation. |
| **AR-03** | **High** | **Blueprint places basic pre-trade risk (`IN-110`) *after* DMA routing (`IN-105`)** | Unbounded DMA order submission without max qty, notional cap, price collar, and kill-switch checks violates institutional safety order. Basic synchronous pre-trade risk **must** sit directly ahead of child-order submission (`VenueGateway`). |
| **AR-04** | **Medium** | **Parent/child `trading_account` and party roles (`owner`, `submitting_party`, `executing_broker`, `destination_venue`) are underspecified** | Currently `orders` has only one string `trader_id`. Without distinguishing these 4 party roles explicitly, broker-mediated orders (`Northstar → Apex → Meridian Core`) blur who owns the economic fill vs who holds exchange `OrderId` uniqueness and cancel rights. |
| **AR-05** | **Medium** | **Cross-broker isolation & broker failure ambiguity need explicit state rules** | A broker (`Apex`) serving multiple buy-side clients (`Northstar`, `Crestline`) must have client-scoped entitlements so Northstar's sales-trader desk never sees Crestline's orders. If a broker-to-exchange submission times out ambiguously, the child order must enter `SUBMIT_UNKNOWN` / `RECOVERING` rather than re-submitting with a new `clientOrderId`. |
| **AR-06** | **Low** | **`ADR-0012` should explicitly address history, export, pagination, lifecycle inspection, and admin APIs** | Enforcing org scoping only on `POST`/`GET /v1/oms/parent-orders` misses secondary leakage paths (`GET /v1/orders`, lifecycle inspector events, future CSV/audit exports, and `/v1/admin/**`). |

---

## 2. Verified Current-State Facts

- **`[VERIFIED]` Modular Monolith & Pure-JDK Core:** `domain/` and `engine/` contain zero Spring/JDBC dependencies (`ArchitectureBoundaryTest`, `5/5`). Matching is single-writer per instrument (`ADR-0001`), exact `BIGINT` ticks/lots (`ADR-0002`), single-TX ACID persistence (`ADR-0003`), idempotent via `UNIQUE (trader_id, client_order_id)` and `UNIQUE (instrument_id, engine_seq, fill_index)` (`ADR-0005`).
- **`[VERIFIED]` Live Schema (`V1`–`V6`):** All 6 Flyway migrations applied. `orders` has `trader_id`, `status IN ('NEW','PARTIALLY_FILLED','FILLED','CANCELED','REJECTED')`, and `ck_orders_qty_conservation`. `order_events.payload_json` is `JSONB` with `"schemaVersion": 1` (`ORDER_ACCEPTED` omits `priceTicks`, which is immutable on `orders`).
- **`[VERIFIED]` Live Identities & Historical Orders (read-only query, zero secrets):**
  - `app_users`: `ops-admin` (`ADMIN`, `trader_id = NULL`, `enabled = t`), `ops-trader` (`TRADER`, `trader_id = demo-trader-1`, `enabled = t`).
  - `orders`: `demo-trader-1` (`47` rows), `trader-alpha` (`42` rows — **no `app_users` row**), `trader-beta` (`2` rows — **no `app_users` row**).
- **`[VERIFIED]` Current Authorisation (`SecurityConfig.java:80-88`, `ExchangeService.java:199,298`):**
  - URL-level `hasRole("ADMIN")` / `hasRole("TRADER")`, `/v1/instruments/**` authenticated, deny-by-default.
  - `ExchangeUserPrincipal` carries `userId`, `displayUsername`, `role`, `traderId`, `enabled` (no `orgId`/`deskId`/`entitlements`).
  - `OrderRepository.findById` and `OrderEventRepository.findByOrderId` take **no** tenant predicate; ownership checks live in `ExchangeService` today.
- **`[VERIFIED]` Existing Test Baseline:** `104/104` unit tests + `19/19` Testcontainers PostgreSQL 16 ITs passing (`ET-301`–`ET-307` `DONE` in `PRODUCT_BACKLOG.md`). `PRODUCT_BACKLOG.xlsx` still needs regeneration to match `PRODUCT_BACKLOG.md`.

---

## 3. Architectural Risks & Omissions in the Blueprint

1. **Missing Entity — `TradingAccount`:** Institutional orders trade on behalf of a fund/account (`FUND-EQ-A`, `HOUSE-APEX`, etc.), distinct from `Organization` (legal entity), `Desk` (internal team), and `User` (human operator). Add `trading_accounts (account_id, org_id, code, account_type)` in `V7` (or as a nullable FK on `parent_orders` for MVP).
2. **Missing 4-Party Attribution on `child_orders`:** Distinguish clearly:
   - `owning_org_id` (economic owner, e.g., `ORG-AM-NORTH`)
   - `submitting_org_id` (party submitting to venue: `ORG-AM-NORTH` for DMA; `ORG-BD-APEX` for broker-mediated)
   - `executing_broker_org_id` (`NULL` for DMA; `ORG-BD-APEX` for broker-mediated)
   - `destination_venue_code` (`MERIDIAN-CORE`)
3. **Broker-to-Exchange Ambiguous State:** If `Apex` routes a child order to `ExchangeService` and loses the response, the child must stay in `SUBMIT_UNKNOWN` (not `REJECTED`) until resolved via `clientOrderId` idempotency lookup (`ADR-0005`). Re-issuing a new `clientOrderId` would risk duplicate fills.
4. **Independent Yet Reconcilable Lifecycles:** A parent order can be `WORKING` while one child is `FILLED`, another is `PARTIALLY_FILLED`, and a third is `CANCELED`. A child cancellation reduces `active_child_qty` and returns qty to `unrouted_qty` **or** increments `parent.canceled_qty` depending on whether the trader chose *Cancel Child* vs *Cancel Parent*. The blueprint did not state this distinction explicitly.
5. **Reconciliation Across Exchange / Broker / Buy-Side:** Need a read-only reconciliation query verifying:
   - `SUM(executions.quantity WHERE child_exchange_link) == SUM(oms_execution_allocations.filled_qty)`
   - `parent_orders.filled_qty == SUM(oms_execution_allocations.filled_qty WHERE parent_order_id)`
   - Zero unallocated venue executions linked to institutional `child_orders`.
6. **Market Data Isolation:** `[VERIFIED]` Current `OrderBookResponseDto` and `TradeDto` contain no `traderId`. Must remain an explicit invariant (enforced by contract test) that `org_id`, `desk_id`, `broker_org_id`, and `parent_order_id` **never** appear in shared market data DTOs.
7. **Authorisation Coverage Gap:** Every read surface—order history, cursor pagination, lifecycle inspector (`fills` + `events`), future exports, and `/v1/admin/**`—must enforce `OrderActorContext` predicates. `ADMIN` accounts at `Meridian Core Exchange` must remain strictly **non-trading** (`SecurityConfig.java:86`).

---

## 4. Detailed Analysis of Outstanding Architectural Decisions

### ADR-0012 — Multi-Tenant Authorisation

| Option | Security / IDOR | Pool & Tx Behavior | Jobs & Recovery | Testability | Complexity | Missing-Context Failure |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **A. App-layer `OrderAuthorizationPolicy` + mandatory SQL `org_id` predicates** | Strong if every repo enforces non-null `OrderActorContext` | Trivial — standard Hikari pool, zero session GUC leakage | Trivial — explicit system context for recovery/rollup | Very high — fast unit + PG ITs | **Low** | Fails compile-time if repo requires `OrderActorContext` |
| **B. PostgreSQL RLS alone** | Strong at DB layer | Risky with Hikari pooled connections (`SET LOCAL` required per TX; forgotten reset leaks tenant!) | Requires `BYPASSRLS` role for migrations, startup recovery, rollup projector | Medium — needs non-superuser app role in Testcontainers | **High** | Silent zero-row returns or cross-tenant bleed if GUC not reset |
| **C. Hybrid (App policy + mandatory SQL predicates + optional RLS later)** | **Strongest (defense in depth)** | Safe when app SQL is primary and RLS uses `SET LOCAL app.org_id` strictly inside explicit tx | Recovery/rollup runs under dedicated non-request system role | High | Medium (Phase 2) | **Fail-closed:** `app.org_id` unset returns 0 rows |

- **Recommendation (`[PROPOSED]`):** Adopt **Option A now** for Phase 1 (`OrderActorContext` mandatory on every institutional repo method — zero `findById(UUID)` without tenant scope — plus `OrderAuthorizationPolicy`), **designed cleanly for Option C** (single `TenantTransactionExecutor` seam) so PostgreSQL RLS can be layered in Phase 2 once multi-org APIs stabilize.
- **Why not RLS on Day 1?** `[VERIFIED]` The codebase uses HikariCP (`application.yml:10`) + Spring JDBC with a single DB user (`exchange_dev`). Adding RLS immediately requires dual DB roles (`migrator` vs `app_user` without `BYPASSRLS`), strict `SET LOCAL` inside every `@Transactional` boundary (including startup recovery and background TWAP scheduler), and breaks legacy non-org tests before the domain exists. Option A gives strong isolation + compile-time safety without connection-pool footguns.
- **Key Guardrail:** Add an `ArchitectureBoundaryTest` rule verifying no institutional repository exposes an unscoped `findById(UUID)` to controllers.

### ADR-0013 — Execution Allocations & Rollup Consistency

| Dimension | Derived-Only (SQL `SUM`) | Async Best-Effort Listener | **Recommended: Durable Outbox / Cursor Projector + `oms_execution_allocations`** |
| :--- | :--- | :--- | :--- |
| **Crash safety** | Safe | **Loses fills on crash** | **Safe** — durable `executions.engine_seq` watermark |
| **Duplicate immunity** | Safe | Vulnerable | **Safe** — `UNIQUE (execution_id, child_order_id)` |
| **Writer-thread impact** | None | None | **None** — runs strictly outside `InstrumentPartition` |
| **Blotter query cost** | Expensive joins at scale | Fast | **Fast** — persisted rollup + periodic recon check |

- **Recommendation (`[PROPOSED]`):**
  1. Preserve `CommandPersistenceService.commitSubmit()` (`ADR-0003`) **unchanged** — exchange matching commits `orders` + `executions` + `order_events` in one ACID transaction without touching OMS tables.
  2. Insert a **durable `oms_execution_allocations` row** (`UNIQUE (execution_id, child_order_id)`) **plus** update `child_orders` and `parent_orders` rollups **in a single separate OMS transaction**, driven by a cursor-based projector reading committed `executions` linked to `child_orders` (advancing `last_projected_seq` per instrument — **zero lost fills on crash, zero double-counting on replay!**).
  3. Trigger the projector eagerly after `VenueGateway` returns from a fill (low latency for UI) **and** on a periodic/startup reconciliation pass (guarantees eventual consistency even if the JVM dies right after exchange `COMMIT`).
  4. Recompute `filled_qty`, `canceled_qty`, `remaining_qty`, and integer/BigInt notional (`SUM(price_ticks * filled_qty)`) strictly from `oms_execution_allocations` — **never** incremental `+=` blind updates!
  5. Keep a read-only reconciliation query verifying `parent.filled_qty == SUM(alloc.filled_qty) == SUM(linked executions.quantity)`.

### ADR-0014 — Legacy Identity & Orphaned Order Migration

- **Verified Current Reality (`[VERIFIED]`):**
  - `ops-admin` (`ADMIN`, `trader_id = NULL`) — no organisation membership.
  - `ops-trader` (`TRADER`, `trader_id = demo-trader-1`) — owns `47` orders.
  - `trader-alpha` (`42` orders) and `trader-beta` (`2` orders) — **orphaned**, zero `app_users` row.
- **Recommendation (`[PROPOSED]`):** **Do NOT silently guess or reassign legacy identities inside a Flyway migration.**
  1. Seed the 4 fictional institutional orgs (`ORG-AM-NORTH`, `ORG-AM-CREST`, `ORG-BD-APEX`, `ORG-EX-CORE`) plus a dedicated quarantine org **`ORG-LEGACY-UNASSIGNED`** (non-trading, zero relationships, visible only to system/venue admin audit).
  2. Keep `app_users.org_id` and `app_users.desk_id` **nullable** in `V7`, with a `CHECK` requiring non-null `org_id` for all **new** institutional users.
  3. Map **no** existing user automatically inside Flyway. Instead, provide an explicit, audited **admin provisioning command/endpoint** (emitting `auth_audit_events`) so an operator explicitly assigns `ops-admin` → `ORG-EX-CORE` and `ops-trader` → `ORG-AM-NORTH` (or creates fresh institutional accounts for `Northstar`, `Crestline`, and `Apex`).
  4. Existing `V1`–`V6` `orders` rows remain untouched in `orders`; legacy `/v1/orders` continues scoping strictly by `principal.traderId()` so `trader-alpha`/`trader-beta` orders are **never** accidentally exposed to any institutional org.
  5. **Rollback safety:** Additive nullable columns + new tables only; disabling institutional routes leaves existing `V1`–`V6` simulator fully operational.

### ADR-0006 & ADR-0007 — Amend, STP, and Pre-Trade Risk

| Decision | Recommendation | Rationale |
| :--- | :--- | :--- |
| **Order Amend / Replace** | **Defer** until after `TWAP` (`IN-109`). | Preserves `accepted_engine_seq` immutability (`ADR-0003`) and avoids doubling state-machine complexity before DMA/Broker/TWAP work end-to-end. Initial workflow uses **Cancel + New Child Slice**. |
| **Self-Trade Prevention (STP)** | **Defer** full engine STP until multi-org live trading, **with an explicit flag/backlog item**. | `[ASSUMPTION]` In an educational simulator where one user may deliberately test both sides of a book, silent cancel-resting STP could confuse demos. Once two independent orgs (`Northstar` vs `Crestline`) trade via separate accounts, add opt-in per-org STP (`CANCEL_NEWEST` / `CANCEL_RESTING`) via a dedicated ADR. |
| **Basic Pre-Trade Risk Gate** | **Move BEFORE DMA routing (essential!).** | Must run synchronously **outside** the matching writer thread, before `VenueGateway` submits any child order to `ExchangeService`. |

**Essential Phase 1 Pre-Trade Risk Checks (block before matching, emit `risk_breach_events`):**
1. **Organisation & trader permission:** active org, active desk, active `client_broker_relationships` (if broker-mediated), `ADMIN` denied.
2. **Instrument restriction:** instrument `status == ACTIVE` (not `HALTED`), allowed for org/desk.
3. **Max order quantity:** `child.qty <= limit.max_order_qty`.
4. **Max order notional (integer `Math.multiplyExact`):** `price_ticks * qty <= limit.max_order_notional_ticks` (for `MARKET`, estimate using best opposing book quote or reject if no reference price).
5. **Price collar:** `LIMIT` price within `±N bps` of reference/last/mid price when a reference exists.
6. **Kill switch:** active org/desk/trader kill switch blocks new child submissions immediately while still allowing **cancellations**.

*(Deferred to Phase 2+ advanced risk: intraday net position/margin limits, real-time buying-power reservations, VaR/credit netting.)*

### `ORDER_ACCEPTED` Event Schema (`schemaVersion: 1`)

- **Recommendation (`[PROPOSED]`):** **Keep `order_events` `ORDER_ACCEPTED` at `schemaVersion: 1` unchanged.**
- **Why:**
  - Exchange-engine events (`order_events`) describe **venue matching mechanics** (`ADR-0003`), where `ReplayEquivalenceIT` (`3/3`) already proves dual-recovery equivalence using immutable `price_ticks` on `orders`.
  - Institutional OMS events (`parent_order_events`, `JSONB`, `schemaVersion: 1`) live in a **separate append-only table** describing business intent (`PARENT_CREATED`, `PARENT_ROUTED`, `BROKER_ACCEPTED`, `CHILD_SLICED`, `ALGO_PAUSED`, `ALLOCATION_RECORDED`).
  - Separating venue events from OMS events prevents polluting the pure-JDK matching engine with institutional concepts and avoids risky migrations on existing `V1`–`V6` event rows.

---

## 5. Proposed Domain Model Corrections (Delta vs Blueprint)

1. Add **`TradingAccount`** (`trading_accounts`) separating economic account from `Organization`, `Desk`, and `User`.
2. Add **4 explicit party columns** on `child_orders`: `owning_org_id`, `submitting_org_id`, `executing_broker_org_id`, `destination_venue_code`.
3. Add **`SUBMIT_UNKNOWN`** transient state on `child_orders` (never auto-retried with a new `clientOrderId`; reconciled via deterministic `clientOrderId` lookup).
4. Add **`last_projected_seq`** watermark table (`oms_projection_state`) for crash-safe, idempotent `oms_execution_allocations` rollup.
5. Distinguish **Cancel Child** (returns qty to `parent.unrouted_qty` or leaves parent open for re-slicing) vs **Cancel Parent** (stops algo, cancels all open children, moves remaining unrouted qty to `parent.canceled_qty`).
6. Keep `ORG-LEGACY-UNASSIGNED` isolated with zero broker relationships and zero trading permissions.

---

## 6. Revised Implementation Dependency Sequence

*(Basic Pre-Trade Risk intentionally moved **ahead** of DMA execution per AR-03.)*

| Phase | Epic | Business Outcome | Deps | Backend / DB / API | Frontend | Security & Essential Tests | Definition of Done |
| :---: | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **1** | **Multi-Org Foundation** | 4 fictional orgs + `ORG-LEGACY-UNASSIGNED`, desks, `trading_accounts`, `client_broker_relationships`. | ADR-0014 approval | `V7` additive migration; `GET /v1/orgs/me`, `/v1/admin/orgs/**`, explicit legacy mapping endpoint. | Org/Desk context badge in top bar. | Admin-only mutations; Flyway IT from empty DB & from `V6`; zero auto-mapping of `ops-trader`. | All orgs seeded; legacy orders untouched; ITs green. |
| **2** | **Org-Scoped Authorisation** | Enforce `OrderActorContext` + `OrderAuthorizationPolicy` on all institutional repos & APIs. | Phase 1 | `OrderActorContext`, `OrderAuthorizationPolicy`, `ArchitectureBoundaryTest` tenant rule. | Hide unauthorized nav/controls (not relied upon for security). | Cross-org matrix IT (`Northstar` vs `Crestline` vs `Apex` vs `ADMIN`); no existence leaks. | Zero unscoped institutional repo queries; IDOR ITs green. |
| **3** | **Parent-Order Model (OMS)** | Buy-side creates, views, cancels, and audits `ParentOrder`s with immutable `parent_order_events`. | Phase 2 | `V8`: `parent_orders`, `parent_order_events`; `/v1/oms/parent-orders/**`. | `Parent Order` tab in Order Ticket; expandable parent blotter. | `target = unrouted + routed`; cross-org denial; pagination & lifecycle inspector tests. | Full parent CRUD + audit timeline green on PG16. |
| **4** | **Child-Order Model & Risk Gate** | Child slices with 4-party attribution + **basic synchronous pre-trade risk gate & kill switches** (AR-03). | Phase 3 | `V9`: `destinations`, `routing_instructions`, `child_orders`, `risk_limits`, `kill_switches`, `risk_breach_events`. | Risk-rejection inline banner; kill-switch indicator. | Concurrent slice `CyclicBarrier` IT; qty/notional/collar/kill-switch block-before-match ITs. | Zero over-allocation; blocked orders never reach engine. |
| **5** | **DMA Execution & Durable Rollup** | Route children DMA → `MERIDIAN-CORE`; idempotent `oms_execution_allocations` projector + recon query. | Phase 4 | `V10`: `oms_execution_allocations`, `oms_projection_state`; `VenueGateway` adapter. | Live fill bars, VWAP, child rows, inspector timeline. | Crash-after-venue-commit replay IT; duplicate exec ignored; reconciliation == 0 breaks. | End-to-end `Northstar` DMA trade + rollup + recon green. |
| **6** | **Broker-Mediated Execution (`Apex`)** | `Northstar` routes to `Apex` (`PENDING_ACCEPT` → `ACCEPTED`/`REJECTED`); `Apex` slices & executes on behalf of client. | Phase 5 | `/v1/broker/orders/**`; live relationship check; `SUBMIT_UNKNOWN` handling. | `Broker Desk` nav view (visible only to `Apex`). | Suspended relationship denial; cross-client (`Northstar` vs `Crestline`) isolation IT. | Full `Northstar → Apex → Meridian Core` trade + rollup green. |
| **7** | **Workstation Integration Polish** | Unified `Trading Desk` integrating parent/child blotter, inspector, and multi-org walkthrough. | Phase 6 | No schema change. | Parent/Child inspector reuse, responsive `390×844` check. | Manual Chrome walkthrough across `Northstar`, `Crestline`, `Apex`, `ADMIN`. | Zero critical console/network defects. |
| **8** | **`TWAP` Assisted Algo** | Deterministic time-sliced child generation with Pause / Resume / Stop and idempotent slice IDs. | Phase 5 | `V11`: `algo_strategies`; `/v1/oms/algos/**`. | Execution Monitor panel + `TWAP` controls. | Fixed-clock determinism IT; restart no-duplicate-slice IT; stop cancels open children. | Trader controls verified end-to-end on PG16. |
| **9** | **`VWAP` & `POV` Algos** | Volume-profile buckets (`VWAP`, bps summing to `10_000`) and live execution participation (`POV`). | Phase 8 | Additive strategy config columns. | Strategy selector & progress bars. | Fixed-clock + live-volume participation + collar tests. | Bit-identical replay under fixed clock. |

---

## 7. Explicit Questions Requiring Your Approval Before Implementation

Please confirm or override these **6 decisions** so we can record formal ADRs and begin Phase 1 (`V7`):

1. **`ADR-0012`:** Approve **Option A** (mandatory `OrderActorContext` + SQL `org_id` predicates + `ArchitectureBoundaryTest` guard) now, with a clean seam to add PostgreSQL RLS in Phase 2?
2. **`ADR-0013`:** Approve the **separate OMS transaction + durable `oms_execution_allocations` cursor projector** (`UNIQUE (execution_id, child_order_id)`, zero matching-thread blocking, eager post-fill trigger + startup reconciliation)?
3. **`ADR-0014`:** Approve **no automatic Flyway mapping** of `ops-admin` / `ops-trader` / `trader-alpha` / `trader-beta`, using `ORG-LEGACY-UNASSIGNED` + an explicit audited admin assignment step?
4. **Pre-Trade Risk Ordering (`ADR-0007`):** Approve moving **basic synchronous pre-trade risk checks** (max qty, notional cap, instrument status, price collar, kill switch) **ahead of DMA routing** (Phase 4 before Phase 5)?
5. **Amend & STP (`ADR-0006`):** Approve **deferring** order amend/replace and engine STP until after `TWAP` (using Cancel + New Slice initially)?
6. **`ORDER_ACCEPTED` Schema:** Confirm keeping `order_events` `ORDER_ACCEPTED` at **`schemaVersion: 1`** and placing institutional lifecycle events in a separate `parent_order_events` table?

---

## 8. Final Decision Disposition (Approved 2026-12-20)

| Decision | Final Status | Authoritative ADR | Key Conditions |
| :--- | :--- | :--- | :--- |
| **`ADR-0012`** Multi-org authorisation | **Accepted** | [ADR-0012](./adr/ADR-0012-multi-organisation-authorisation.md) | App-layer `OrderActorContext` + `OrderAuthorizationPolicy` + mandatory SQL predicates + `TenantTransactionExecutor` seam for future RLS; fail-closed; arch & cross-org tests. |
| **`ADR-0013`** Durable OMS execution projection | **Accepted (with conditions)** | [ADR-0013](./adr/ADR-0013-durable-oms-execution-projection.md) | Durable cursor (`oms_projection_state`), separate OMS tx, `UNIQUE(execution_id, child_order_id)`, startup reconciliation + discrepancy check; eager wake-up is optimisation only. |
| **`ADR-0014`** Legacy identity migration | **Accepted** | [ADR-0014](./adr/ADR-0014-legacy-identity-migration.md) | No auto-mapping in Flyway; `ORG-LEGACY-UNASSIGNED` quarantine; preserve historical orders (`demo-trader-1`, `trader-alpha`, `trader-beta`); explicit audited admin provisioning. |
| **`ADR-0007`** Basic pre-trade risk & `SUBMIT_UNKNOWN` | **Accepted** | [ADR-0007](./adr/ADR-0007-basic-pre-trade-risk-and-submit-unknown.md) | 7 mandatory synchronous checks before DMA routing (overflow-safe math); explicit `SUBMIT_UNKNOWN` state reconciled by original `client_order_id` (no blind retry). |
| **`ADR-0006`** Amend, STP & event boundaries | **Accepted (with modification)** | [ADR-0006](./adr/ADR-0006-amend-stp-and-event-boundaries.md) | Defer amend/replace until after `TWAP`; enforce minimum `(owning_org_id, trading_account_id)` STP **before** automated execution; keep `ORDER_ACCEPTED` `schemaVersion: 1` unchanged and use separate OMS event tables. |
