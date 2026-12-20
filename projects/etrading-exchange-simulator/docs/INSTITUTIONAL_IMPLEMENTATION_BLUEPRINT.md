# Meridian Institutional eTrading Lab — Institutional Equities Implementation Blueprint

> **Document Status:** `APPROVED DIRECTION — ADRs ACCEPTED` (documentation only).  
> **Scope Guard:** No production code, Flyway migrations, API contracts, or backlog statuses were modified to produce this document.  
> **Authoritative Decisions:** [ADR-0012](./adr/ADR-0012-multi-organisation-authorisation.md), [ADR-0013](./adr/ADR-0013-durable-oms-execution-projection.md), [ADR-0014](./adr/ADR-0014-legacy-identity-migration.md), [ADR-0006](./adr/ADR-0006-amend-stp-and-event-boundaries.md), [ADR-0007](./adr/ADR-0007-basic-pre-trade-risk-and-submit-unknown.md).  
> **Data Policy:** Fictional organisations (`Northstar`, `Crestline`, `Apex`, `Meridian Core Exchange`) and synthetic instruments (`ACME`, `NOVA`, `KITE`) only. Zero real employer, customer, or proprietary data.

---

## Executive Summary

The repository currently houses a verified, single-venue, modular-monolith exchange simulator (**Java 21, Spring Boot 3.3.5, Spring JDBC, PostgreSQL 16, Flyway `V1`–`V6`, React 18 + strict TypeScript + Vite**). All persistence, concurrency, recovery, and idempotency integration tests (`ET-301`–`ET-307`) pass against real PostgreSQL 16 (`104/104` unit tests, `19/19` Testcontainers ITs, `50/50` repo validation checks).

**Core Architectural Finding:** The existing modular monolith and deterministic matching engine **do not need to be rewritten** to become **Meridian Institutional eTrading Lab**. The institutional layers—organisations, desks, relationships, buy-side parent orders, sell-side broker workflow, pre-trade risk gate, DMA/broker execution connectivity, and assisted execution algorithms (`TWAP` → `VWAP` → `POV`)—should be built as sibling bounded contexts sitting strictly **above** the single-writer matching engine.

---

## A. Current-State Assessment

### A.1 Verified Existing Capabilities

| Layer | Status | Verified Evidence in Repository |
| :--- | :--- | :--- |
| **Pure-JDK Domain & Engine** | `DONE` | `src/main/java/com/nischay/exchange/domain/` and `engine/` enforced as JDK-only by `ArchitectureBoundaryTest` (`5/5`). Exact `BIGINT` price ticks and quantities (ADR-0002). |
| **Deterministic Matching** | `DONE` | `MatchingEngine`, `OrderBook`, `PriceLevel`, `StagedDelta` — single-writer per instrument (ADR-0001), price-time priority, `GTC`/`IOC`, `LIMIT`/`MARKET`, immutable `accepted_engine_seq`. |
| **PostgreSQL Persistence & Flyway** | `DONE` (`V1`–`V6`) | `V1__initial_schema.sql`, `V2__seed_fictional_instruments.sql`, `V3__allow_rejected_order_price_type_mismatch.sql`, `V4__add_orders_trader_created_id_index.sql`, `V5__create_auth_users_and_audit.sql`, `V6__create_spring_session_tables.sql`. |
| **Atomic Tx & Recovery (`ET-301`–`ET-307`)** | `DONE` | `CommandPersistenceService` (`@Transactional`), `CommandPersistenceIT` (mid-tx rollback + `StagedDelta.rollback()`), `StartupRecoveryIT` (readiness `503` + real post-commit `QueryTimeoutException` reload), `CancelRaceIT` (`1,000` binary + `500` partial-fill races), `ReplayEquivalenceIT` (`3/3` FIFO + post-reconstruction equivalence), `ExecutionRepositoryIT` (`3/3` 150-row concurrent keyset pagination + `limit=200` fix). |
| **Authentication & RBAC (`ET-801`–`ET-805`)** | `DONE` | Spring Security + Spring Session JDBC (`EXCHANGE_SID` `HttpOnly` cookie), BCrypt hashes (`app_users`), `SpaCsrfTokenRequestHandler` (`X-XSRF-TOKEN`), `AbsoluteSessionTimeoutFilter` (fail-closed), `LoginRateLimiter` (`Semaphore(4)`), `AuthSecurityIT` (`1/1`). Roles: `ADMIN`, `TRADER`, `VIEWER`. |
| **REST API (`ET-401`–`ET-404`)** | `DONE` | `OrderController` (`/v1/orders`, `/cancel`, `/{id}`, list w/ `OrderCursor`), `MarketDataController` (`/v1/instruments`, `/order-book`, `/trades`), `AuthController`, `AdminUserController`. RFC 9457 `ProblemDetail` errors. `ExchangeApiIT` (`2/2`). |
| **Workstation Frontend (UI-01 + Polish)** | Built (Manual Chrome Check Pending) | `frontend/src/App.tsx` (Meridian dark charcoal shell, sidebar nav, `<select>` instrument picker, connectivity/session pills), `MarketWatchPanel.tsx`, `MarketStatsStrip.tsx`, `OrderBookLadder.tsx`, `TradeTape.tsx`, `OrderEntryForm.tsx` (green `BUY` / red `SELL`), `OrdersPanel.tsx`, `OrderLifecycleInspector.tsx` (drawer timeline over persisted `fills` + `events`), `AdminUsersPanel.tsx`, `LoginScreen.tsx`. `npm run build` green (`239 ms`). |

### A.2 Current Domain Boundaries & Order Lifecycle

- `domain/` (`Order`, `Instrument`, `Execution`, `PriceTicks`, `Quantity`, `OrderId`, `TradeId`) has zero Spring/JDBC dependencies.
- `engine/` (`MatchingEngine`, `OrderBook`, `PriceLevel`, `StagedDelta`) depends only on `domain/` and JDK.
- `service/` (`ExchangeService`, `InstrumentPartition`) owns single-writer queues, idempotency lookup, and recovery orchestration.
- `persistence/` (`OrderRepository`, `ExecutionRepository`, `OrderEventRepository`, `InstrumentRepository`, `CommandPersistenceService`) owns explicit Spring JDBC SQL.
- `auth/` (`SecurityConfig`, `ExchangeUserPrincipal`, `AuthService`, `AuthUserRepository`, `AuthAuditRepository`) owns authentication and role checks.
- **Current Order States (`V1` CHECK constraint):** `NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`. Conservation invariant: `original_qty = filled_qty + remaining_qty + canceled_qty` (accepted); all zeros for `REJECTED`.

### A.3 Current Security & Tenancy Limitations

| Area | Current State | Limitation for Multi-Organisation Platform |
| :--- | :--- | :--- |
| **Tenant Model** | Flat `orders.trader_id` (`VARCHAR(64)`) and `app_users.trader_id` (`UNIQUE`). | No concept of organisation, desk, membership, or client–broker relationship. |
| **Principal** | `ExchangeUserPrincipal` holds `userId`, `displayUsername`, `role`, `traderId`, `enabled`. | No `orgId`, `orgType`, `deskId`, or entitlement set. |
| **Authorization** | URL-level `hasRole("TRADER")` / `hasRole("ADMIN")` in `SecurityConfig.java:83-88` + `existing.traderId().equals(traderId)` in `ExchangeService.java:199,298`. | Single flat role cannot distinguish Northstar vs Crestline vs Apex vs Exchange Operator. |
| **Repository Scoping** | `OrderRepository.findById` and `OrderEventRepository.findByOrderId` do not accept a tenant predicate. | Ownership is enforced only in `ExchangeService`; future callers could accidentally bypass it unless repositories enforce tenant context. |
| **Rate Limiting & CSRF** | Global `Semaphore(4)` on login; manual login/logout relies on client calling `fetchCsrf()`. | Adequate for local/lab use; per-IP throttling and server-side CSRF token rotation remain hardening items. |

### A.4 Frontend Capabilities & Gaps

- **Exists:** Dark charcoal institutional shell, left navigation (`Trading Desk`, `Orders`, `Execution Analytics [PLAN]`, `Risk [PLAN]`, `Compliance [PLAN]`, `Operations`), live Market Watch, L2 depth ladder, Trade Tape, green/red Order Ticket, institutional blotter, and slide-over **Order Lifecycle Inspector** drawer.
- **Gaps:** No desk selector, no Parent Order Ticket, no DMA vs Broker routing selector, no Parent/Child expandable blotter hierarchy, no TWAP/VWAP/POV algo controls or Execution Monitor, and no organisation/desk context badge. Manual Chrome verification for `ET-501`–`ET-503` and `ET-806` remains open.

### A.5 Technical Debt Affecting the Institutional Roadmap

1. **Redundant index:** `V1` `idx_orders_trader_created` is a prefix duplicate of `V4` `idx_orders_trader_created_id`.
2. **Minor pagination hygiene:** `TradeCursor.decode(null)` throws `NullPointerException` (vs `IllegalArgumentException` in `OrderCursor.decode(null)`); `OrderRepository.findByTraderCursor` lacks `limit < 1` and half-null cursor guards.
3. **`ORDER_ACCEPTED` `schemaVersion: 1` omits `priceTicks`:** Fast recovery works cleanly from `orders`, and dual replay equivalence reads immutable `priceTicks` from `orders` (`ReplayEquivalenceIT`). Pure standalone event sourcing would require an approved `schemaVersion: 2` ADR.
4. **Backlog drift:** `PRODUCT_BACKLOG.xlsx` has not yet been regenerated after `ET-302`, `ET-303`, `ET-306`, and `ET-307` were marked `DONE` in `PRODUCT_BACKLOG.md`.
5. **Reconciliation note on existing docs:** `INSTITUTIONAL_PLATFORM_VISION.md` includes Fixed-Income RFQ (`Meridian Capital Bank`), Smart Order Routing, and post-trade settlement as future phases. This blueprint strictly scopes **Institutional Equities first** (Northstar, Crestline, Apex, Meridian Core Exchange) with DMA + Broker-Mediated execution and TWAP → VWAP → POV.

---

## B. Target Product Experience — Buy-Side Execution Trader Journey

Primary persona: **Buy-Side Execution Trader** at **Northstar Asset Management (`ORG-AM-NORTH`)**, Equities Execution Desk.

| Stage | What the Trader Sees | Actions Available | System / Backend Behavior |
| :--- | :--- | :--- | :--- |
| **1. Sign In & Desk Context** | Meridian login screen (zero market data exposed pre-auth). After login, top bar shows `username · Northstar Asset Management · Equities Exec Desk · SESSION: CONTINUOUS`. | Sign in; switch active desk if entitled to multiple desks; log out. | Server-side PostgreSQL session loads `orgId`, `orgType`, `deskId`, `entitlements`. |
| **2. Monitor Liquidity** | **Market Watch** (`ACME`, `NOVA`, `KITE`), **Instrument Overview** (BBO, spread, last, vol, engine seq), **Market Depth** ladder, **Trade Tape**. | Select instrument via `<select>` dropdown or Market Watch row; adjust book depth (`5`–`50`); load older trades. | Live polling over authenticated `/v1/instruments/**` endpoints (zero private tenant data leaked in market data). |
| **3. Create Parent Order** | **Parent Order Ticket** (separate tab/toggle in Order Ticket panel): Instrument, Side (`BUY`/`SELL` green/red), Target Quantity, Order Type (`LIMIT`/`MARKET`), Limit Price (tick-validated), Time-in-Force, Notes/Client Ref. | Save as `DRAFT` or Submit as `NEW` parent order. | Persists `parent_orders` row owned by `ORG-AM-NORTH` + `desk_id`; appends `PARENT_CREATED` event. Zero exchange impact yet. |
| **4. Choose Execution Path** | Routing mode selector on the Parent Order: **DMA (`MERIDIAN-CORE`)** or **Broker-Mediated (`APEX`)** (only authorized counterparties shown from `client_broker_relationships`). | Select destination, optionally attach an execution strategy (`MANUAL` or `TWAP`, later `VWAP`/`POV`). | Validates active relationship & pre-trade risk limits; records `routing_instructions`. |
| **5. Execute (Manual or Assisted Algo)** | **Execution Monitor** shows target qty, routed qty, filled qty, remaining qty, unrouted qty, average fill price (fixed-point), and active algo schedule slices. | Create manual child slice; launch `TWAP` (start/duration/interval/slice cap); **Pause**, **Resume**, or **Stop** algo; cancel individual child orders. | Child orders route via DMA directly to `ExchangeService` or via Apex broker queue → `ExchangeService`. **Trader stays in control at all times.** |
| **6. Monitor Partial Fills & Rollup** | **Parent/Child Order Blotter**: expandable parent rows displaying child slices, fill bars, status pills (`WORKING`, `PARTIALLY_FILLED`, `FILLED`, `PAUSED`, `CANCELED`), and Apex broker status where broker-mediated. | Expand/collapse children; filter `Open` / `All History`; refresh; paginate older orders. | Exchange fills roll up idempotently into child and parent aggregates (`parent_qty = filled + open + canceled + unrouted`). |
| **7. Inspect Lifecycle & Audit** | **Order Lifecycle Inspector** slide-over drawer showing parent or child summary, quantity conservation bar, executions table, and chronological immutable timeline. | Inspect any owned parent/child order; expand raw event JSON; refresh state. | Reads persisted `parent_order_events`, `child_orders`, `order_events`, and `executions` strictly scoped by organisation & relationship rules. |

---

## C. Institutional Domain Model

### C.1 Existing Entities (Preserve Unchanged)

- `Instrument` (`instruments` — `V1`, `V2`)
- `Order` (`orders` — `V1`, `V3`, `V4`) — represents a **venue-level child/exchange order**
- `Execution` (`executions` — `V1`)
- `EngineEvent` (`order_events` — `V1`)
- `AppUser` (`app_users` — `V5`)
- `auth_audit_events` (`V5`)
- `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES` (`V6`)

### C.2 Proposed New Entities (Additive `V7+` Migrations — Not Yet Created)

```mermaid
erDiagram
    ORGANIZATIONS ||--o{ DESKS : contains
    ORGANIZATIONS ||--o{ APP_USERS : employs
    DESKS ||--o{ APP_USERS : assigns
    ORGANIZATIONS ||--o{ CLIENT_BROKER_RELATIONSHIPS : "client or broker"
    DESKS ||--o{ PARENT_ORDERS : originates
    ORGANIZATIONS ||--o{ PARENT_ORDERS : owns
    DESTINATIONS ||--o{ ROUTING_INSTRUCTIONS : targets
    PARENT_ORDERS ||--o{ ROUTING_INSTRUCTIONS : configures
    PARENT_ORDERS ||--o{ ALGO_STRATEGIES : runs
    PARENT_ORDERS ||--o{ CHILD_ORDERS : splits_into
    ALGO_STRATEGIES ||--o{ CHILD_ORDERS : schedules
    CHILD_ORDERS |o--o| ORDERS : "maps to exchange"
    PARENT_ORDERS ||--o{ PARENT_ORDER_EVENTS : audits
    EXECUTIONS ||--o{ EXECUTION_ALLOCATIONS : rolls_up
    CHILD_ORDERS ||--o{ EXECUTION_ALLOCATIONS : attributes
```

| Entity (Table) | Key Fields | Core Invariant |
| :--- | :--- | :--- |
| **`Organization`** (`organizations`) | `org_id`, `code` (`ORG-AM-NORTH`, `ORG-AM-CREST`, `ORG-BD-APEX`, `ORG-EX-CORE`), `name`, `org_type` (`BUY_SIDE`, `BROKER_DEALER`, `EXCHANGE`), `status` | Unique `code`; immutable `org_type` once orders exist. |
| **`Desk`** (`desks`) | `desk_id`, `org_id` FK, `code`, `name`, `desk_type` (`EXECUTION`, `PM`, `SALES_TRADING`, `RISK`, `COMPLIANCE`, `OPS`) | Unique `(org_id, code)`. |
| **`UserEntitlement`** (`user_entitlements`) | `user_id` FK, `desk_id` FK, `permission` (`PARENT_CREATE`, `PARENT_ROUTE`, `CHILD_SUBMIT`, `ALGO_CONTROL`, `BROKER_ACCEPT`, `RISK_OVERRIDE`, `AUDIT_READ`, `ORG_ADMIN`) | Explicit deny-by-default; additive to `app_users.role`. |
| **`ClientBrokerRelationship`** (`client_broker_relationships`) | `relationship_id`, `client_org_id` FK, `broker_org_id` FK, `status` (`ACTIVE`, `SUSPENDED`), `dma_allowed` (`BOOLEAN`), `max_parent_qty` (`BIGINT`) | Unique `(client_org_id, broker_org_id)`; must be `ACTIVE` before broker routing. |
| **`Destination`** (`destinations`) | `destination_id`, `code` (`MERIDIAN-CORE`, `APEX`), `dest_type` (`VENUE`, `BROKER`), `org_id` FK | Canonical target catalog for DMA vs broker routing. |
| **`ParentOrder`** (`parent_orders`) | `parent_order_id`, `client_ref`, `owning_org_id`, `owning_desk_id`, `created_by_user_id`, `instrument_id`, `side`, `order_type`, `price_ticks`, `target_qty`, `routed_qty`, `filled_qty`, `canceled_qty`, `status`, `routing_mode` (`DMA`/`BROKER`), `broker_org_id`, `version` | `target_qty = unrouted_qty + routed_qty`; `filled_qty + canceled_qty <= target_qty`; optimistic lock `version`. |
| **`RoutingInstruction`** (`routing_instructions`) | `routing_id`, `parent_order_id`, `destination_id`, `mode` (`DMA`/`BROKER`), `broker_status` (`NONE`, `PENDING_ACCEPT`, `ACCEPTED`, `REJECTED`), `routed_at`, `accepted_at` | Audit record of where and when a parent was routed. |
| **`AlgoStrategy`** (`algo_strategies`) | `algo_id`, `parent_order_id`, `algo_type` (`TWAP`, `VWAP`, `POV`), `status` (`CREATED`, `RUNNING`, `PAUSED`, `STOPPED`, `COMPLETED`), `target_qty`, `released_qty`, `slice_count`, `interval_seconds`, `start_at`, `end_at`, `max_participation_bps`, `next_slice_at`, `random_seed` | `released_qty <= target_qty`; deterministic scheduling via injected `Clock` + `random_seed`. |
| **`ChildOrder`** (`child_orders`) | `child_order_id`, `parent_order_id`, `algo_id` (nullable), `destination_id`, `exchange_order_id` (nullable FK → `orders.order_id`), `client_order_id`, `side`, `order_type`, `price_ticks`, `qty`, `filled_qty`, `remaining_qty`, `canceled_qty`, `status` | Unique `(exchange_order_id)` when non-null; `SUM(child.qty - child.canceled_qty) <= parent.target_qty`. |
| **`ExecutionAllocation`** (`oms_execution_allocations`) | `allocation_id`, `execution_id` FK (`executions.trade_id`), `child_order_id` FK, `parent_order_id` FK, `filled_qty`, `price_ticks`, `allocated_at` | Unique `(execution_id, child_order_id)` — **guarantees idempotent rollup with zero double counting**. |
| **`ParentOrderEvent`** (`parent_order_events`) | `event_id`, `parent_order_id`, `seq`, `event_type`, `actor_user_id`, `actor_org_id`, `payload_json` (`JSONB`, `schemaVersion=1`), `correlation_id`, `occurred_at` | Append-only audit trail mirroring `order_events`. |

*(Backward compatibility: `app_users.org_id` and `app_users.desk_id` start nullable or backfilled to a default exchange/lab org during migration so existing `V1`–`V6` orders and legacy `/v1/orders` calls remain valid.)*

---

## D. Multi-Organisation Security Model

### D.1 Isolation Principles

1. **Server-derived identity only:** `OrderActorContext` (`userId`, `orgId`, `orgType`, `deskId`, `role`, `traderId`, `entitlements`) is built exclusively from the authenticated PostgreSQL session (`ExchangeUserPrincipal`). Request headers (`X-Trader-Id`, any future `X-Org-Id`) are **never** trusted.
2. **Deny-by-default authorization:** `OrderAuthorizationPolicy` checks **both** organisation ownership **and** active `client_broker_relationships` **and** desk entitlement before reading or mutating any institutional record.
3. **Mandatory SQL tenant predicates:** Every institutional repository query requires an explicit `orgId` (or `brokerOrgId` for broker queues) in its `WHERE` clause — never "fetch by ID then filter in memory."
4. **No existence oracle:** Cross-organisation lookups return `404` (or `403` consistently per endpoint contract) without leaking whether a foreign `parent_order_id` or `child_order_id` exists.

### D.2 Permission Matrix — Initial Four Organisations

| Capability / Data | Northstar (`ORG-AM-NORTH`, Buy-Side) | Crestline (`ORG-AM-CREST`, Buy-Side) | Apex (`ORG-BD-APEX`, Broker-Dealer) | Meridian Core (`ORG-EX-CORE`, Exchange) |
| :--- | :---: | :---: | :---: | :---: |
| Shared L1/L2 Market Data & Trade Tape | Read | Read | Read | Read |
| Own Parent Orders (`Northstar`) | CRUD / Route / Control | **DENY** | **DENY** *(unless routed to Apex)* | Venue-admin audit only (policy-gated) |
| Own Parent Orders (`Crestline`) | **DENY** | CRUD / Route / Control | **DENY** *(unless routed to Apex)* | Venue-admin audit only |
| Broker-Routed Orders (`Northstar → Apex`) | Read + Cancel Request + Pause/Stop | **DENY** | Accept / Reject / Slice / Route / Cancel | Venue child orders only |
| Exchange Venue Orders (`orders` table) | Own DMA child orders only | Own DMA child orders only | Apex-submitted child orders only | All venue orders (no private parent strategy) |
| Legacy `/v1/orders` (`TRADER`) | Preserved (session `trader_id`) | Preserved (session `trader_id`) | Preserved (session `trader_id`) | `ADMIN` cannot trade |
| User / Org / Relationship Admin | None | None | None | `ADMIN` only (cannot trade) |

### D.3 Endpoints & Repositories Requiring Org-Aware Authorisation

- **New institutional controllers:** `/v1/oms/parent-orders/**`, `/v1/oms/algos/**`, `/v1/broker/orders/**`, `/v1/admin/orgs/**`, `/v1/admin/relationships/**`.
- **New repositories (all require explicit `OrderActorContext` / `orgId`):** `ParentOrderRepository`, `ChildOrderRepository`, `AlgoStrategyRepository`, `ExecutionAllocationRepository`, `OrganizationRepository`, `RelationshipRepository`.
- **Existing endpoints preserved:** `/v1/instruments/**` (shared public-to-authenticated market data — **never** include `org_id`, `desk_id`, or `trader_id` in book/trade DTOs), `/v1/orders/**` (remains strictly scoped to `principal.traderId()`).

### D.4 Key Security Risks & Mitigations

| Risk | Mitigation |
| :--- | :--- |
| **IDOR on `/v1/oms/parent-orders/{id}`** | SQL `WHERE parent_order_id = :id AND (owning_org_id = :orgId OR broker_org_id = :orgId)` + `ClientBrokerRelationship` active check. |
| **Cross-tenant leakage in shared market data** | Market data DTOs (`OrderBookResponseDto`, `TradeDto`) explicitly exclude `orgId`, `deskId`, `traderId`, `parentOrderId`. |
| **Privilege escalation (`BUY_SIDE` acting as `BROKER`)** | Validate `actor.orgType() == BROKER_DEALER` on `/v1/broker/**` endpoints; validate `ADMIN` remains strictly non-trading. |
| **Stale session after relationship suspension** | Check `client_broker_relationships.status = 'ACTIVE'` live from PostgreSQL on every broker route/slice/accept operation. |

---

## E. OMS / EMS Architecture

```mermaid
flowchart TB
    UI["Meridian Institutional Workstation (React + TS)"]
    OMS["Buy-Side OMS (Parent Orders, Lifecycle, Rollup)"]
    EMS["EMS & Execution Controller (Child Slicing, TWAP/VWAP/POV)"]
    RISK["Risk & Compliance Gateway (Pre-Trade Checks, Relationship Guard)"]
    CONN["Execution Connectivity (DMA Adapter | Apex Broker Adapter)"]
    ENG["Existing Meridian Core Engine (Single-Writer per Instrument, Pure JDK)"]
    DB[("PostgreSQL 16 (V1..V6 + Additive V7+)")]

    UI --> OMS
    UI --> EMS
    OMS --> EMS
    EMS --> RISK
    RISK --> CONN
    CONN --> ENG
    OMS -. "transactional" .-> DB
    EMS -. "transactional" .-> DB
    ENG -. "CommandPersistenceService" .-> DB
```

### E.1 Quantity Conservation Invariants

1. **Parent Order:**
   - `target_qty = unrouted_qty + active_child_qty + filled_qty + canceled_qty`
   - Enforced atomically by locking the parent row (`SELECT ... FOR UPDATE`) and checking optimistic `version` before creating or enlarging any child slice.
2. **Child Order (mapped 1:1 to `orders` when sent to exchange):**
   - Inherits the existing `V1` matching-engine conservation invariant verbatim: `original_qty = filled_qty + remaining_qty + canceled_qty`.
   - `OrderId.deterministic(traderId, clientOrderId)` is **unchanged** for all venue orders.

### E.2 Partial Fills, Aggregation & Idempotency

- When a child order executes on the exchange engine, `ExecutionRollupService` records rows in `oms_execution_allocations` with `UNIQUE (execution_id, child_order_id)` inside a PostgreSQL transaction.
- Re-processing the same fill event hits the unique constraint and becomes a safe no-op — **zero double counting**.
- Parent rollup calculates `filled_qty = SUM(alloc.filled_qty)`, updates `parent_orders.status` (`WORKING` → `PARTIALLY_FILLED` → `FILLED` / `CANCELED`), and calculates display VWAP using exact integer/BigInt notional accumulation (`SUM(price_ticks * qty) / SUM(qty)` — zero floats!).

### E.3 Cancellation, Replacement & Failure Handling

- **Cancel Parent:** Marks parent `CANCEL_PENDING`, stops any attached `RUNNING` algo, issues cancels to all open child orders, and transitions parent to `CANCELED` (or `FILLED` if a race filled the remaining qty first) once all children reach terminal state.
- **Amend/Replace (Deferred to post-MVP):** Never mutate `accepted_engine_seq` on an exchange order; price/qty-up amends follow cancel/replace semantics via a formal ADR.
- **Writer-thread protection:** **Zero** OMS, relationship, risk, or rollup SQL queries ever run inside `InstrumentPartition`'s single-writer thread. All institutional calls execute **outside** the matching lock.

---

## F. Execution Connectivity (DMA & Broker-Mediated + FIX 4.4 Plan)

| Logical Boundary | Responsibility |
| :--- | :--- |
| **Buy-Side OMS (`oms/`)** | Owns `parent_orders`, routing intent, allocations, and buy-side audit trail. |
| **Broker OMS/EMS (`broker/` + `ems/`)** | Owns `PENDING_ACCEPT` → `ACCEPTED` / `REJECTED` client-order desk workflow for Apex, plus broker-managed child slicing. |
| **Exchange Gateway (`connectivity/`)** | Explicit `VenueGateway` interface translating child commands into `ExchangeService.submitOrder` / `cancelOrder` with deterministic `clientOrderId` mapping (`child-{childOrderId}`). |
| **Matching Engine (`engine/` + `service/`)** | Unchanged deterministic single-writer engine. |

### Incremental FIX 4.4 Simulation Strategy

- **No fake "JSON-renamed-to-FIX":** Build a real, pure-Java FIX 4.4 tag-value codec (SOH `\u0001` delimiter, `BodyLength (9)`, `CheckSum (10)`, monotonic `MsgSeqNum (34)`).
- **Phase F1 (Optional Transport Over REST):** Inbound `35=D` (`NewOrderSingle`), `35=F` (`OrderCancelRequest`); outbound `35=8` (`ExecutionReport`), `35=9` (`OrderCancelReject`). Store raw & parsed frames in append-only `fix_messages` for audit replay.
- **Phase F2:** Session state machine (`35=A` Logon, `35=0` Heartbeat, `35=2` ResendRequest) persisted in `fix_sessions`.
- **Order ID mapping:** FIX `ClOrdID (11)` maps 1:1 to `clientOrderId` (preserving idempotency); `Price (44)` converts via existing `TickConverter` (`RoundingMode.UNNECESSARY`).

---

## G. Execution Algorithms (`TWAP` → `VWAP` → `POV`)

### Staged Implementation Order

1. **`TWAP` (Implement FIRST):** Zero external market-volume forecast dependency; pure deterministic time-slice schedule driven by injected `Clock`. Proves the entire `AlgoStrategy` FSM (`CREATED` → `RUNNING` → `PAUSED` → `STOPPED` / `COMPLETED`), child generation, trader intervention, crash recovery, and rollup pipeline end-to-end.
2. **`VWAP` (Second):** Extends `TWAP` with a deterministic intraday volume-profile curve (bucket weights summing to `10_000` bps — zero floats!).
3. **`POV` (Third):** Reacts to live committed `executions` volume on the target instrument (participation rate in `bps`, e.g. `1000` = `10%`), capped by remaining parent qty and optional limit price collar.

### Operational Safety & Recovery Rules

- **Scheduler:** Single-threaded Spring scheduler (or explicit tick trigger in tests with fixed `Clock`) polling `algo_strategies WHERE status = 'RUNNING' AND next_slice_at <= :now`.
- **Idempotent slice IDs:** Each slice uses deterministic `clientOrderId = algo-{algoId}-slice-{sliceIndex}`, so crashes or duplicate scheduler ticks can **never** emit duplicate child orders.
- **Trader controls:**
  - `PAUSE`: Transitions `RUNNING` → `PAUSED` immediately; stops releasing new slices (leaves open children resting unless trader cancels them).
  - `RESUME`: Transitions `PAUSED` → `RUNNING`; recomputes remaining schedule over remaining qty.
  - `STOP`: Transitions `RUNNING`/`PAUSED` → `STOPPED` and requests cancellation of all open children.
- **Failure handling:** If a child slice is rejected by risk or exchange, transition algo to `PAUSED` with explicit `reasonCode` so the trader investigates rather than retrying blindly in a tight loop.

---

## H. Trader Workstation Design (Evolving UI-01)

Keep the existing dark graphite/charcoal palette (`#0b0e12` / `#12171e`, `tabular-nums`, green `#16c784`, red `#ea3943`, amber `#f5a523`, sharp corners) and evolve the existing components incrementally:

- **Top Bar:** Meridian brand, Org & Desk indicator (`Northstar · Equities Exec`), Instrument `<select>` dropdown (`ACME` / `NOVA` / `KITE`), Venue `CONNECTED`/`OFFLINE`, Session pill, User & Role, `Logout`.
- **Left Navigation:** `Trading Desk` (live), `Orders` (Parent/Child Blotter), `Execution Monitor` (Algos), `Broker Desk` (visible to Apex only), `Execution Analytics [PLAN]`, `Risk [PLAN]`, `Compliance [PLAN]`, `Operations` (`ADMIN` live + ops placeholder).
- **Trading Desk Desktop Grid:**
  - Left column: **Market Watch** (existing) + **Order Ticket** (tabs: `Venue Direct` existing + `Parent Order` with DMA/Broker & TWAP config).
  - Center column: **Market Depth / Order Book** (existing).
  - Right column: **Trade Tape** (existing) + compact **Execution Monitor** widget (when a parent/algo is selected).
  - Bottom full width: **Parent / Child Order Blotter** (expandable parent rows showing child orders, reusing `OrderLifecycleInspector` drawer for both parent and child timelines).
- **Mobile (`390×844`):** Single-column stack, horizontally scrollable compact tables, top nav rail collapses cleanly.

---

## I. Dependency-Aware Implementation Roadmap

| Story ID | Epic | Business Purpose & Scope | Deps | DB / API Changes | Security & Tests |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`IN-101`** (`DONE`) | Multi-Org Core | Seed 4 fictional orgs (`Northstar`, `Crestline`, `Apex`, `Meridian Core`) + `ORG-LEGACY-UNASSIGNED`, desks, `trading_accounts`, relationships, and nullable `app_users.org_id/desk_id` w/ composite FK `fk_app_users_org_desk`. | Phase 0 sign-off | `V7` (`organizations`, `desks`, `trading_accounts`, `client_broker_relationships`); `com.nischay.exchange.org.*` records/repos. | `OrganizationDomainTest` (`3/3`), `OrganizationFoundationIT` (`3/3` PG16 empty + `V6→V7` w/ 91 legacy orders), `mvn clean verify` (`107/107` unit, `22/22` ITs), Final Review: **`APPROVE`**. |
| **`IN-102`** | Org Authz & Isolation | Add `OrderActorContext` + `OrderAuthorizationPolicy`; enforce SQL tenant predicates across new repos. | `IN-101` | No migration. Extend `ExchangeUserPrincipal` (preserve legacy `TRADER`). | Cross-org matrix IT (Northstar vs Crestline vs Apex vs Admin). |
| **`IN-103`** | Parent Order Domain | Pure-JDK `ParentOrder`, `RoutingInstruction`, state machine, quantity conservation (`target = unrouted + routed`). | `IN-102` | Pure Java (`institutional/domain`); no Spring/JDBC. | Exhaustive transition & conservation unit tests. |
| **`IN-104`** | Buy-Side OMS API & Persistence | Create/list/get/cancel parent orders + `parent_order_events`; idempotency & cursor pagination. | `IN-103` | `V8`: `parent_orders`, `parent_order_events`; `/v1/oms/parent-orders/**`. | PG16 rollback, idempotency, cross-org IDOR ITs. |
| **`IN-105`** | DMA Routing & Child Slicing | Route parent order DMA → `MERIDIAN-CORE`; create `ChildOrder` slices; map 1:1 to `orders`; enforce `SUM(child) <= parent`. | `IN-104` | `V9`: `destinations`, `routing_instructions`, `child_orders`; `/v1/oms/parent-orders/{id}/route|slice`. | Concurrent slice race IT (`CyclicBarrier`); zero over-allocation. |
| **`IN-106`** | Execution Aggregation & Rollup | Idempotent fill attribution into `oms_execution_allocations` + parent VWAP/status rollup. | `IN-105` | `V10`: `oms_execution_allocations` (`UNIQUE(execution_id, child_order_id)`). | Partial/full/cancel rollup IT + duplicate replay IT. |
| **`IN-107`** | Broker-Mediated Workflow (`Apex`) | Route parent to `Apex` (`PENDING_ACCEPT` → `ACCEPTED`/`REJECTED`), broker desk queue & child slicing. | `IN-106` | `/v1/broker/orders/**`; relationship status check on every action. | Suspended-relationship denial & cross-broker IDOR ITs. |
| **`IN-108`** | Workstation UI Upgrade (Parent/Child) | Add Org/Desk badge, `Parent Order` ticket tab (DMA/Apex), expandable Parent/Child blotter, reuse `OrderLifecycleInspector`. | `IN-106` | Frontend only (live APIs, zero mocks). | Strict TS build + manual Chrome walkthrough (Northstar + Apex + Crestline). |
| **`IN-109`** | `TWAP` Assisted Algo Engine | Deterministic `TWAP` scheduler (`Clock` + seeded `Random`), idempotent slice IDs, Pause/Resume/Stop, Execution Monitor UI. | `IN-106` | `V11`: `algo_strategies`; `/v1/oms/algos/**`. | Deterministic fixed-clock schedule IT + crash restart no-dup-slice IT. |
| **`IN-110`** | Pre-Trade Risk Gate (Equities) | Synchronous order qty/notional/price-collar check before routing child orders; org/trader kill switch. | `IN-105` | `V12`: `risk_limits`, `kill_switches`, `risk_breach_events`. | Reject-before-match IT + kill-switch isolation IT. |
| **`IN-111`** | `VWAP` & `POV` Algorithms | Intraday volume-profile curve (`VWAP`) and live execution-volume participation (`POV`). | `IN-109` | Additive columns/strategies; no breaking changes. | Fixed-clock determinism & limit-collar tests. |
| **`IN-112`** | FIX 4.4 Gateway Simulator | Pure-Java tag-value codec (`35=D/F/8/9`), `fix_messages` audit log, `ClOrdID` mapping. | `IN-107` | `V13`: `fix_sessions`, `fix_messages`; `POST /v1/fix/messages`. | Codec checksum/gap/malformed frame unit & IT tests. |

---

## J. Approved Architectural Decisions & Revised 12-Step Sequence

All six architectural decisions from [INSTITUTIONAL_ARCHITECTURE_REVIEW.md](./INSTITUTIONAL_ARCHITECTURE_REVIEW.md) are **Accepted**:

| ADR | Summary |
| :--- | :--- |
| [ADR-0012](./adr/ADR-0012-multi-organisation-authorisation.md) | App-layer `OrderActorContext` + `OrderAuthorizationPolicy` + mandatory SQL `org_id` predicates + fail-closed + `TenantTransactionExecutor` seam for future RLS. |
| [ADR-0013](./adr/ADR-0013-durable-oms-execution-projection.md) | Durable cursor (`oms_projection_state`), separate OMS tx, `UNIQUE(execution_id, child_order_id)`, startup reconciliation & discrepancy check. Eager wake-up is optimisation only. |
| [ADR-0014](./adr/ADR-0014-legacy-identity-migration.md) | No auto-mapping in Flyway; `ORG-LEGACY-UNASSIGNED` quarantine; preserve `demo-trader-1` (`47`), `trader-alpha` (`42`), `trader-beta` (`2`); explicit audited admin assignment. |
| [ADR-0007](./adr/ADR-0007-basic-pre-trade-risk-and-submit-unknown.md) | 7 mandatory synchronous pre-trade checks before DMA routing (overflow-safe math) + explicit `SUBMIT_UNKNOWN` state reconciled by original `client_order_id`. |
| [ADR-0006](./adr/ADR-0006-amend-stp-and-event-boundaries.md) | Defer amend/replace until after `TWAP`; minimum `(owning_org_id, trading_account_id)` STP **before** automated execution; keep `ORDER_ACCEPTED` `schemaVersion: 1` and use separate `parent_order_events`, `child_order_events`, `broker_order_events`. |

### Revised 12-Step Dependency-Aware Sequence

*(Why step 4 precedes steps 8–9 and 11: basic pre-trade risk is required before any order leaves DMA/broker routing per `ADR-0007`, and minimum STP must exist before automated `TWAP`/`VWAP`/`POV` execution per `ADR-0006`. Steps 5–6 define the parent/child tables before step 7 projects exchange fills onto them.)*

1. **Multi-organisation & trading-account foundations** (`organizations`, `desks`, `trading_accounts`, `client_broker_relationships`, `V7` — additive only).
2. **Organisation-scoped authorisation** (`OrderActorContext`, `OrderAuthorizationPolicy`, `TenantTransactionExecutor` seam, `ArchitectureBoundaryTest` guard, cross-org negative ITs).
3. **Legacy identity quarantine & explicit provisioning** (`ORG-LEGACY-UNASSIGNED`, nullable `app_users.org_id`/`desk_id`, audited admin assignment endpoint — zero auto-mapping).
4. **Basic pre-trade risk & minimum STP** (`risk_limits`, `kill_switches`, `risk_breach_events`, 7 mandatory synchronous checks, `(owning_org_id, trading_account_id)` STP guard).
5. **Parent-order model & lifecycle** (`parent_orders`, `parent_order_events`, quantity conservation `target = unrouted + routed`, cancel-parent semantics).
6. **Child-order model & lifecycle** (`destinations`, `routing_instructions`, `child_orders`, `child_order_events`, 4-party attribution, `SUBMIT_UNKNOWN` state, cancel-child semantics).
7. **Durable OMS execution projection** (`oms_projection_state`, `oms_execution_allocations` w/ `UNIQUE(execution_id, child_order_id)`, separate OMS tx, startup reconciliation & discrepancy check).
8. **DMA routing** (`VenueGateway` adapter calling `ExchangeService` **outside** writer lock, gated by step 4 risk check, feeding step 7 projector).
9. **Broker-mediated routing & `SUBMIT_UNKNOWN` recovery** (`broker_order_events`, `Apex` client-order queue, live relationship check, startup/retry reconciliation by original `client_order_id`).
10. **Trader workstation integration** (org/desk context badge, `Parent Order` ticket tab, expandable parent/child blotter, `Broker Desk` view, lifecycle inspector reuse).
11. **`TWAP` assisted algorithm** (`algo_strategies`, fixed-clock deterministic scheduler, idempotent `algo-{id}-slice-{n}` IDs, Pause/Resume/Stop, Execution Monitor UI — STP already active from step 4).
12. **`VWAP` & `POV` algorithms** (deterministic bps volume-profile curve and live committed-volume participation with price collar).

*(Note: `ADR-0008` through `ADR-0011` remain unallocated for future phases such as SOR, FIX 4.4, auctions, and post-trade clearing/settlement.)*

---

## Contradictions & Cross-Check Notes

1. **Scope narrowing vs earlier vision doc:** [INSTITUTIONAL_PLATFORM_VISION.md](./INSTITUTIONAL_PLATFORM_VISION.md) includes Fixed-Income RFQ (`Meridian Capital Bank`), Smart Order Routing, and clearing/settlement. This blueprint intentionally defers FI RFQ, SOR, and post-trade clearing until the Institutional Equities Core (`Northstar` / `Crestline` / `Apex` / `Meridian Core Exchange`) is working end-to-end.
2. **`PRODUCT_BACKLOG.xlsx` sync:** `PRODUCT_BACKLOG.md` reflects `ET-301`–`ET-307` as `DONE`, while the Excel workbook needs regeneration at the next approved backlog update.
3. **Manual browser verification (`ET-501`–`ET-503`, `ET-806`):** Remains open; no story status was changed by this planning task.
