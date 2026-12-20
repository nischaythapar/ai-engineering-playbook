# Strategic Product Transformation — Institutional eTrading Platform Blueprint

> **Status:** `Proposed` — **For human review and approval. Zero code, schemas, ADRs, or API contracts have been modified.**  
> **Inspiration Notice:** Publicly known institutional trading *business workflows* (buy-side OMS/EMS, sell-side client order handling, FIX messaging, SOR, execution algos, fixed-income RFQ) serve purely as **conceptual references**. This platform has an **original identity, architecture, fictional ecosystem, and interface** — zero proprietary layouts, branding, source code, or real customer data.  
> **Prioritization:** **Phase A — Coherent Institutional Equities Workflow** first; **Phase B — Fixed-Income RFQ & Dealer Quoting** second.

---

## 1. Institutional Product Vision

Evolve the **eTrading Exchange Simulator** into an **original, educational multi-institution electronic trading platform** (working title: **Meridian Institutional eTrading Lab**) modeling the real end-to-end interplay between **buy-side asset managers**, **sell-side broker-dealers**, **dealer banks**, **venue operators**, **risk/compliance**, and **post-trade operations** inside a single modular-monolith Java 21 / Spring Boot / PostgreSQL codebase.

### Fictional Participating Ecosystem

| Institution ID | Fictional Name | Type | Desks | Role in Ecosystem |
| :--- | :--- | :--- | :--- | :--- |
| `ORG-AM-NORTH` | **Northstar Asset Management** | Buy-Side Asset Manager | Equities PM Desk, FI Credit Desk | Originates institutional block orders, manages funds & allocations, sends RFQ inquiries |
| `ORG-AM-CREST` | **Crestline Global Capital** | Buy-Side Asset Manager | Quant Equities Desk, Treasury Desk | Independent competing buy-side (strictly isolated from Northstar) |
| `ORG-BD-APEX` | **Apex Institutional Securities** | Sell-Side Broker-Dealer | Cash Equities Sales-Trading, Algo Execution | Receives client orders, applies credit/risk checks, runs TWAP/VWAP/POV algos, routes to venues |
| `ORG-BK-MERID` | **Meridian Capital Bank** | Bank / Fixed-Income Dealer | IG Bond Market-Making, Rates Desk | Streams dealer axes, responds to FI RFQs with two-way firm/indicative quotes |
| `ORG-EX-CORE` | **Meridian Core Exchange** | Exchange / Venue Operator | Market Ops, Surveillance, Clearing Ops | Shared deterministic matching engine, sessions/auctions, L1/L2 market data, clearing & settlement |

*(Plus internal functional teams modeled via desk entitlements: Risk & Compliance, Middle/Back-Office Operations.)*

---

## 2. Business Capability Map (17 Target Capabilities)

| # | Capability | Track | Phase | Key Institutional Invariant |
| :---: | :--- | :---: | :---: | :--- |
| 1 | Institutional Order Management System (OMS) | Equities | **Phase 1 (P0)** | Parent order conservation: `parentQty == routedQty + unroutedQty` |
| 2 | Execution Management System (EMS) | Equities | **Phase 1 (P0)** | Child-order slicing, live blotter, deterministic fill rollup to parent |
| 3 | Buy-Side & Sell-Side Workflows | Equities | **Phase 1 (P0)** | Explicit client-to-broker routing (`ACCEPT`, `WORKING`, `REJECT`, `DONE_FOR_DAY`) |
| 4 | Institutional Client Order Management | Equities | **Phase 1 (P0)** | Authorized client relationship links; zero cross-client visibility |
| 5 | Pre-Trade Risk & Credit Management | Equities | **Phase 1 (P0)** | Synchronous risk/credit check **before** routing or matching; scoped kill switches |
| 6 | Market Data & Level 2 Order Books | Equities | **Phase 1 (P1)** | Sequenced L1 BBO + L2 depth + SSE stream with gap resync |
| 7 | Market Operations & Trading Sessions | Equities | **Phase 1 (P0)** | Session FSM (`PRE_OPEN`/`OPENING_AUCTION`/`CONTINUOUS`/`HALTED`/`CLOSED`) |
| 8 | Smart Order Routing (SOR) | Equities | **Phase 2 (P1)** | Deterministic routing across simulated Primary + Dark/Midpoint venues |
| 9 | Algorithmic Execution (`TWAP`, `VWAP`, `POV`) | Equities | **Phase 2 (P1)** | Seeded/deterministic schedule slicing; pause/resume/cancel-children atomically |
| 10 | FIX Protocol Gateway Simulator | Equities | **Phase 2 (P1)** | Canonical FIX 4.4 tag/value parser & state machine (`35=D/F/G/8/9/V/W`) over REST/TCP |
| 11 | Trade Capture, Allocations & Confirmations | Post-Trade | **Phase 2 (P1)** | `SUM(allocationQty) == blockExecutedQty` exact integer conservation |
| 12 | Portfolio, Position & P&L Management | Post-Trade | **Phase 1 (P0)** | Exact integer/scaled double-entry ledger reconciled with executions |
| 13 | Simulated Clearing & Settlement | Post-Trade | **Phase 2 (P1)** | Idempotent `T+1` netting + 3-way reconciliation (`exec == pos == settle`) |
| 14 | Trade Surveillance & Compliance | Governance | **Phase 3 (P2)** | Deterministic wash/spoof/cancel-ratio rules over immutable event log |
| 15 | Transaction Cost & Execution Analytics (TCA) | Analytics | **Phase 3 (P2)** | Arrival slippage, VWAP, spread capture, venue fill quality (zero float math) |
| 16 | Incident Management & Operational Monitoring | Ops | **Phase 3 (P2)** | Prometheus `p50`/`p95`/`p99`, SLO alerts, incident log linked to kill switches |
| 17 | Fixed-Income RFQ & Dealer Quoting | **Fixed Income** | **Phase 4 (P2)** | Multi-dealer RFQ state machine, quote expiry, deterministic best-quote & tie-break |

---

## 3. Actor & Permission Matrix (Multi-Institution RBAC)

Extends existing `ADMIN` / `TRADER` / `VIEWER` authentication (server-side PostgreSQL sessions, BCrypt, CSRF) with **institution + desk + relationship entitlements** (additive migration — zero breaking change to existing `app_users`).

| Actor / Persona | Org Type | Parent Orders (OMS) | Child / Algo Orders (EMS) | FIX / SOR | FI RFQ | Allocations & Settle | Risk / Kill Switch | Surveillance | Admin / Users |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Buy-Side PM / Trader** | Asset Mgr | Own org CRUD | View routed | View | Initiate / Accept | Submit allocs | View own limits | None | None |
| **Sell-Side Sales Trader** | Broker-Dealer | Authorized clients | Accept / Release | View | — | Confirm | View client limits | None | None |
| **Sell-Side Exec Trader** | Broker-Dealer | View accepted | Slice / Route / Algo | Run | — | — | View desk limits | None | None |
| **FI Dealer / Quoter** | Bank / Dealer | — | — | — | Respond / Stream Axe | Confirm | View desk limits | None | None |
| **Risk Officer** | Any / Exchange | Read-only scoped | Read-only scoped | Read | Read | Read | **Configure & Kill** | View alerts | None |
| **Compliance Analyst** | Exchange / Broker | Read-only audit | Read-only audit | Read | Read | Read | Read | **Manage Alerts** | None |
| **Middle/Back-Office Ops** | Any / Exchange | Read | Read | Read | Read | **Run Settle / Recon** | Read | Read | None |
| **Venue Admin (`ADMIN`)** | Exchange | None (no trade!) | None | Config | None | Ops view | Exchange switch | Read | **Full Users & Orgs** |
| **Read-Only Observer (`VIEWER`)** | Any | Market data only | None | None | None | None | None | None | None |

**Hard Isolation Rules:**
1. A buy-side org (`ORG-AM-NORTH`) **never** sees `ORG-AM-CREST`'s parent orders, child orders, allocations, RFQ inquiries, or portfolio.
2. A broker-dealer (`ORG-BD-APEX`) sees **only** orders explicitly routed to it under an active `client_broker_relationships` row.
3. A dealer (`ORG-BK-MERID`) in a multi-dealer RFQ sees **only** its own quote — never competing dealers' quotes (`in_competition` blind quoting!).
4. The exchange (`ORG-EX-CORE`) holds the shared deterministic order book, session state, and execution tape; private order identities remain org-scoped.

---

## 4. End-to-End Institutional Workflows

### 4.1 Workflow A — Institutional Equities (Priority 1)
1. **Order Origination (`ORG-AM-NORTH`):** Portfolio Manager creates a **Parent Block Order** (`BUY 50,000 ACME`, limit `100.50`, account group `FUND-EQ-A/B`).
2. **Client-to-Broker Routing:** PM routes parent order to authorized broker `ORG-BD-APEX` (`PENDING_ACCEPT` → broker **Accepts** → `ACCEPTED` / `WORKING`).
3. **Pre-Trade Risk & Credit Gate:** Synchronous check validates broker/client kill switches, credit limit, notional cap, fat-finger collar, and position limit **before** any child order is created.
4. **Execution Strategy (EMS):** Sell-side execution trader runs either:
   - Manual child slices (`LIMIT`/`MARKET`/`IOC`/`FOK`/`POST_ONLY`), **or**
   - **Algo Engine** (`TWAP`, `VWAP`, `POV`) generating child orders deterministically on schedule, **or**
   - **Smart Order Router (SOR)** scoring Primary Exchange vs. simulated Midpoint Dark Pool.
5. **Deterministic Matching (`ORG-EX-CORE`):** Existing single-writer per-instrument engine executes fills with integer ticks, emits immutable `order_events`, and writes `executions`.
6. **Rollup & Confirmations:** Child fills roll up atomically into parent order average fill price & status (`PARTIALLY_FILLED` → `DONE_FOR_DAY` / `FILLED`).
7. **Post-Trade Allocation & Settlement:** Buy-side allocates executed `50,000` across `FUND-EQ-A (30,000)` + `FUND-EQ-B (20,000)` (invariant: exact sum). Broker confirms; Ops runs idempotent `T+1` settlement & 3-way reconciliation.
8. **Surveillance & TCA:** Async rules evaluate wash/spoofing/cancel-ratio alerts; TCA computes arrival slippage, VWAP variance, and venue fill mix.

### 4.2 Workflow B — Fixed-Income RFQ & Dealer Quoting (Priority 2)
1. **Dealer Axes:** `ORG-BK-MERID` (and optional second fictional dealer) publishes indicative axes (`CUSIP-SIM-01`, `IG Corp 2031`, buy/sell size, spread/yield/price ticks).
2. **RFQ Creation (`ORG-AM-NORTH`):** Buy-side submits `RFQ` (`BUY 2,000,000 par`, fictional bond, `expiresAt = +60s`) to selected dealers via authorized relationships.
3. **Blind Quoting:** Invited dealers respond (`QUOTED`, price in integer basis-point ticks / yield ticks, valid until expiry). **Dealers never see competitors' quotes.**
4. **Selection / Trade:** Buy-side clicks **Accept** on the best firm quote before expiry → deterministic state transition `QUOTED` → `TRADED` (all competing quotes auto-marked `DONE_AWAY` / `PASSED`). Expiry transitions unanswered RFQs to `EXPIRED`.
5. **Post-Trade Capture:** Generates a bond `execution` + trade confirmation + allocation + `T+1` settlement instruction using the same exact-arithmetic ledger.

---

## 5. Domain Context Map (Bounded Contexts inside Modular Monolith)

```text
  [Identity & Entitlements] ──(org/desk/role/relationship)──┐
                                                             ▼
  [Client OMS] ──(route/accept)──► [Broker EMS / Algos / SOR / FIX]
                                         │
                                         ▼ (pre-trade risk gate)
                                  [Risk & Credit] ◄── [Kill Switch]
                                         │
                                         ▼ (child order commands)
  [Market Ops & Sessions] ──► [Core Exchange Engine (SINGLE WRITER)]
                                  │          │            │
                 ┌────────────────┘          │            └────────────────┐
                 ▼                           ▼                             ▼
       [Market Data L1/L2]       [Portfolio & Ledger]          [FI RFQ Context]
                 │                           │                             │
                 └───────────────────────────┴──────────────┬──────────────┘
                                                            ▼
                                     [Post-Trade: Allocations, Clearing & Settlement]
                                                            │
                                 ┌──────────────────────────┴──────────────────────────┐
                                 ▼                                                     ▼
                     [Surveillance & Audit]                                [TCA & Ops Incidents]
```

Existing `domain/` and `engine/` remain **pure JDK** (enforced by `ArchitectureBoundaryTest`). New institutional contexts live in sibling packages (`org`, `oms`, `ems`, `algo`, `sor`, `fix`, `rfq`, `risk`, `portfolio`, `settlement`, `marketdata`, `surveillance`, `tca`, `ops`).

---

## 6. Proposed Epic & Story Backlog (Equities First, Then FI RFQ)

*(High-level roadmap table; exact stories are synchronized only after human approval — existing `PRODUCT_BACKLOG.md` remains untouched for `EP-01`–`EP-20` until approved.)*

| Phase | Proposed Epics | Core Stories (Summary) |
| :--- | :--- | :--- |
| **Phase 0 (Close Existing)** | Existing `M4`/`M6` | `ET-307` (`CancelRaceIT`, `ReplayEquivalenceIT`), manual Chrome login/UI walkthrough (`ET-501`–`ET-503`, `ET-806`) |
| **Phase 1 — Equities Core** | `EP-21` Multi-Institution & Entitlements, `EP-10`–`EP-13` (from [INSTITUTIONAL_ROADMAP.md](./INSTITUTIONAL_ROADMAP.md)) | Orgs/desks/relationships (`V7+`), parent/child OMS/EMS workflow, amend priority rules, trading sessions & auctions, synchronous pre-trade risk & kill switches, double-entry portfolio/PnL ledger |
| **Phase 2 — Execution & Post-Trade** | `EP-22` SOR & Multi-Venue, `EP-23` Execution Algos, `EP-24` FIX 4.4 Simulator, `EP-14`–`EP-15` | Simulated Primary + Dark Midpoint venue, deterministic `TWAP`/`VWAP`/`POV`, FIX message codec/session state machine, block allocations + confirmations + `T+1` settlement & 3-way recon, L1/L2 SSE feed |
| **Phase 3 — Control & Analytics** | `EP-16`–`EP-19` | Deterministic surveillance rules + reconstructable audit timeline, scaled-math TCA, Prometheus/SLO incident management, read-only AI Ops Copilot |
| **Phase 4 — Fixed Income RFQ** | `EP-25` FI Instruments & Dealer Axes, `EP-26` Multi-Dealer RFQ Engine | Fictional bond reference data (coupon/maturity/price ticks), dealer axes, blind RFQ quoting, quote expiry & `TRADED`/`DONE_AWAY` FSM, FI post-trade settlement |
| **Phase 5 — Showcase & Ops** | `EP-20` Agentic Showcase, `ET-703` Cloud Deploy | Multi-agent provenance CI check, eval harness, zero-cost HTTPS deployment on Always Free VM |

---

## 7. Technical Architecture Evolution Plan

- **Stay Modular Monolith:** Single deployable Spring Boot 3.3.5 (Java 21) artifact + PostgreSQL 16 + React/TS/Vite. No Kafka, Redis, or microservices unless benchmarks **prove** a bottleneck requiring an ADR.
- **Deterministic Algo / SOR Scheduling:** Inject a virtualizable `Clock` + seeded `Random` so `TWAP`/`VWAP`/`POV` schedules and `SOR` tie-breaks replay bit-identically in tests.
- **Dual-Venue Without Microservices:** Model Primary Exchange and Dark Midpoint Pool as separate in-memory `InstrumentPartition` registries inside the monolith, routed through the exact same atomic PostgreSQL persistence pattern.
- **Async Fan-Out Off Matching Thread:** Surveillance, TCA, SSE market data, and FIX outbound drop-copy read committed events asynchronously via bounded queues — never blocking the matching writer thread.

---

## 8. Data Model Evolution Proposal (Append-Only `V7+`)

*(Existing `V1`–`V6` tables and historical rows remain 100% untouched.)*

- **Tenancy & Entitlements:** `organizations`, `desks`, `user_entitlements`, `client_broker_relationships` (nullable FK backfills preserving legacy rows).
- **OMS / EMS:** `parent_orders` (client block order, owning org, routed broker org, status FSM, rollup qty/avg price), `parent_child_links`, `algo_strategies` (`TWAP`/`VWAP`/`POV` params, schedule state), `order_amendments`.
- **Multi-Venue / FIX:** `venues`, `fix_sessions` (CompIDs, seq nums, heartbeat state), `fix_messages` (append-only raw + parsed canonical log for replay).
- **Risk / Sessions / Ledger:** `trading_sessions`, `auction_results`, `risk_limits`, `kill_switches`, `risk_breach_events`, `trader_accounts`, `positions`, `ledger_entries`.
- **Post-Trade:** `allocations` (`CHECK` / transactional sum = executed qty), `trade_confirmations`, `settlement_batches`, `settlement_instructions`, `reconciliation_runs`, `reconciliation_breaks`.
- **Fixed-Income RFQ:** `fi_instruments`, `dealer_axes`, `rfqs`, `rfq_invites`, `rfq_quotes`.
- **Surveillance / Analytics / Ops:** `surveillance_rules`, `surveillance_alerts`, `tca_daily_metrics`, `ops_incidents`.

---

## 9. API Evolution Proposal

Additive endpoints under `/v1` (zero breaking changes to existing `/v1/orders`, `/v1/instruments`, `/v1/auth`, `/v1/admin` contracts):

- **Orgs & Relationships:** `GET /v1/orgs/me`, `GET/POST /v1/admin/orgs`, `POST /v1/admin/relationships`
- **Client OMS & EMS:** `POST/GET /v1/oms/parent-orders`, `POST /v1/oms/parent-orders/{id}/route`, `POST /v1/ems/orders/{id}/accept|reject|slice|algo`
- **Algos / SOR:** `POST /v1/ems/algos/{id}/pause|resume|cancel`, `GET /v1/ems/algos/{id}/progress`, `GET /v1/venues`
- **FIX Gateway:** `POST /v1/fix/messages` (simulated inbound FIX 4.4 string), `GET /v1/fix/sessions`, `GET /v1/fix/messages` (audit)
- **Risk & Sessions:** `GET /v1/instruments/{symbol}/session`, `POST /v1/admin/instruments/{symbol}/session`, `GET /v1/risk/limits/me`, `PUT /v1/admin/risk/limits`, `POST/DELETE /v1/admin/risk/kill-switches`
- **Portfolio & Post-Trade:** `GET /v1/portfolio/{,positions,ledger}`, `POST /v1/post-trade/allocations`, `POST /v1/admin/settlement/run`, `GET /v1/admin/reconciliation/runs`
- **FI RFQ:** `GET/POST /v1/fi/axes`, `POST/GET /v1/fi/rfqs`, `POST /v1/fi/rfqs/{id}/quotes`, `POST /v1/fi/rfqs/{id}/accept`
- **Surveillance / TCA / Stream:** `GET /v1/instruments/{symbol}/stream` (SSE), `GET /v1/admin/surveillance/alerts`, `GET /v1/tca/summary`

---

## 10. FIX Integration Simulation Design (FIX 4.4 Subset)

- **Scope:** Pure-Java FIX 4.4 tag-value codec (checksum tag `10`, body length `9`, SOH `\u0001` delimiter) supporting:
  - Inbound: `35=D` (`NewOrderSingle`), `35=F` (`OrderCancelRequest`), `35=G` (`OrderCancelReplaceRequest`), `35=V` (`MarketDataRequest`), `35=0`/`35=A` (`Heartbeat`/`Logon`).
  - Outbound: `35=8` (`ExecutionReport`: `OrdStatus` / `ExecType`), `35=9` (`OrderCancelReject`), `35=W` (`MarketDataSnapshotFullRefresh`).
- **Session State Machine:** Per-`SenderCompID`/`TargetCompID` monotonic `MsgSeqNum` tracking in PostgreSQL (`fix_sessions`), sequence gap detection, and `ResendRequest` simulation.
- **Mapping to Core Engine:** FIX `ClOrdID (11)` maps cleanly to existing `clientOrderId` idempotency key; prices (`44`) convert via `TickConverter` (`RoundingMode.UNNECESSARY` — zero floats!).
- **Transport:** Phase 1 exposes a **REST FIX Gateway endpoint** (`POST /v1/fix/messages`) + UI FIX Message Inspector so it works cleanly behind Caddy/HTTPS with zero extra raw TCP port exposed publicly; optional local-only TCP acceptor socket can be toggled for educational FIX client demos.

---

## 11. Security & Multi-Institution Isolation Design

- **Mandatory Org-Scoped Queries:** Every private repository query accepts a non-null `orgId` (and `traderId`/`brokerOrgId` where applicable) derived **exclusively** from the authenticated session principal — **never** from request headers or JSON bodies.
- **Authorization Layers:**
  1. Spring Security URL/role filter chain (deny-by-default).
  2. Service-layer `EntitlementGuard` validating active `organization`, `desk`, and `client_broker_relationships`.
  3. Automated cross-tenant IDOR integration tests (`CrossInstitutionIsolationIT`) proving `ORG-AM-NORTH` cannot read/mutate `ORG-AM-CREST` data and dealers cannot view rival RFQ quotes.
- **Defense-in-Depth Option (ADR candidate):** Evaluate PostgreSQL Row-Level Security (RLS) for secondary tenant-isolation enforcement alongside JDBC `WHERE` clauses.
- **Auditability:** Append-only `auth_audit_events`, `order_events`, `order_amendments`, `risk_breach_events`, and `fix_messages` with `correlation_id` and UTC timestamps; zero secrets/hashes logged.

---

## 12. AI Agent Engineering Workflow

Follows the 7-role adversarial model defined in [INSTITUTIONAL_ROADMAP.md](./INSTITUTIONAL_ROADMAP.md) §7:

1. **Product Analyst** → refines workflow, org boundaries, edge cases, and Given/When/Then ACs.
2. **Software Architect** → drafts ADRs (`ADR-0006`–`ADR-0014`), schema migrations, and API specs.
3. **Human Gate 1** → approves ADRs, contracts, and scope before any code is written.
4. **Implementation Agent** → implements one approved story at a time with minimal diffs.
5. **Test Engineer** → writes/runs unit, property, concurrency, cross-institution IDOR, and recovery tests.
6. **Security & Performance Reviewers** (independent read-only) → challenge isolation, auth, overflow, allocations, SQL plans, and writer-thread blocking.
7. **Release Reviewer + Human Gate 2/3/4** → verifies test evidence, rollback safety, backlog sync, and explicit approval before commit/push/deploy.

---

## Immediate Decision Requested from You

Before any ADR, migration, backlog update, or code is written:

1. Do you approve the **fictional institutional ecosystem** (`Northstar`, `Crestline`, `Apex`, `Meridian Capital Bank`, `Meridian Core Exchange`) and working name?
2. Do you approve **Phase 0 → Phase 1 (Institutional Equities Core) → Phase 2 (SOR/Algos/FIX/Post-Trade) → Phase 3 (Surveillance/TCA/Ops) → Phase 4 (Fixed-Income RFQ)** sequencing?
3. Should we proceed next by:
   - Closing **`ET-307`** (`CancelRaceIT` + `ReplayEquivalenceIT`), **and/or**
   - Drafting the first batch of formal ADRs (`ADR-0006` OMS/TIF/STP, `ADR-0007` Risk & Ledger, `ADR-0011` Sessions & Auctions, `ADR-0012` Multi-Institution Isolation)?
