# Institutional Upgrade Roadmap — eTrading Exchange Simulator

> **Status:** `Proposed` — **Awaiting human approval before implementing any new features, schema migrations, ADRs, or API contract changes.**  
> **Scope:** Educational institutional electronic trading & market infrastructure simulator. Fictional instruments (`ACME`, `NOVA`, `KITE`), synthetic data only — **zero** real exchanges, brokers, or market data.  
> **Dual Mission:** (1) Demonstrate credible institutional trading & market-infrastructure engineering; (2) Showcase rigorous, evidence-gated **agentic AI software engineering**.

---

## 0. Evidence-Based Audit of Current Repository State

*(Checked directly against files, migrations, and test suites on `2026-12-20` — not assumed from prior summaries.)*

| Area | Current Evidence in Repo | Honest Status |
| :--- | :--- | :--- |
| **Domain & Matching Core (`M2`, `M3`)** | Pure-JDK `domain/` & `engine/`, `ArchitectureBoundaryTest` (`5/5`), `MatchingEnginePropertyTest`, unit suite (`103/103` passing) | **Verified** |
| **Persistence & Schema (`M1`, `M4`)** | Flyway `V1`–`V6` verified on PostgreSQL 16; `PersistenceAndRecoveryIT` (`3/3` passing). **Gap:** `CancelRaceIT`, `ReplayEquivalenceIT`, and dedicated 8-thread/16-thread stress ITs (`ET-307`) are **not yet written**. | **Partially verified (`ET-301`–`ET-307` stay `BLOCKED`)** |
| **REST API (`M5`)** | `OrderController`, `MarketDataController`, `GlobalExceptionHandler`, `GET /v1/orders` (`GAP-04`), `ExchangeApiIT` (`2/2` passing). Independent re-review: **`APPROVE`**. | **Verified** |
| **Authentication & RBAC (`EP-09`)** | `SecurityConfig`, `SpaCsrfTokenRequestHandler`, `AuthService`, `AdminUserController`, `AuthServiceTest` (`3/3`), `AuthSecurityIT` (`1/1` passing). **Gap:** Manual Chrome login walkthrough (`ET-806`) pending. | **Backend verified; UI walkthrough pending** |
| **Frontend (`M6`)** | React 18 + strict TS + Vite; `LoginScreen`, `AdminUsersPanel`, role-aware `App.tsx`, `OrdersPanel` wired to `GET /v1/orders`. Build green (`237 ms`). **Gap:** Automated browser E2E not available in session; manual walkthrough pending. | **Build verified; browser E2E pending (`ET-501`–`ET-503` `BLOCKED`)** |
| **Observability & Perf (`M7`)** | Actuator exposes `health,info,metrics` only. **Gap:** No Prometheus registry (`GAP-02`), no JMH `benchmarks/` module, no load-test report. | **Not started (`BACKLOG`)** |
| **Deployment (`ET-703`)** | [DEPLOYMENT.md](./DEPLOYMENT.md) feasibility & Compose architecture proposed. Zero cloud resources provisioned. | **Not started (`BACKLOG`)** |

---

## 1. Revised Product Vision

Transform the **eTrading Exchange Simulator** from a single-workflow educational limit order book into a **modular-monolith institutional trading & market-infrastructure laboratory** that models the real end-to-end lifecycle of an electronic exchange:

`Session Governance → Pre-Trade Risk & Kill Switch → Deterministic OMS & Matching (Continuous + Auctions) → Atomic Event Persistence → Real-Time L1/L2 Market Data → Portfolio & Position Ledger → Simulated T+1 Settlement & Reconciliation → Market Surveillance → Execution Analytics (TCA) → Operational Observability & Read-Only AI Copilot`

Every new feature must enforce **real financial semantics and testable invariants** (never cosmetic CRUD screens), while preserving the existing core guarantees:
- Modular monolith (no Kafka/Redis/microservices without a justified ADR).
- Single writer per instrument & deterministic price-time priority.
- Exact integer price ticks & lot quantities (`long` / `BigDecimal` at boundaries — zero `float`/`double` for money).
- Append-only Flyway migrations (`V1`–`V6` immutable), immutable `order_events` & deterministic recovery.
- Server-side PostgreSQL sessions, `ADMIN` / `TRADER` / `VIEWER` strict RBAC, zero self-registration, zero hardcoded secrets.

---

## 2. Business Capability Map

| # | Capability | Priority | Epic | Existing Baseline | Key Financial / Engineering Invariant |
| :---: | :--- | :---: | :---: | :--- | :--- |
| 1 | Advanced Order Management System (OMS) | **P0** | `EP-10` | `LIMIT`/`MARKET`, cancel only | Price-time priority rules on amend; STP; atomic `FOK`; deterministic stop triggers |
| 2 | Market Operations & Trading Sessions | **P0** | `EP-11` | Static `ACTIVE`/`HALTED` flag | Explicit session FSM; deterministic uncrossing auction price/volume/allocation |
| 3 | Pre-Trade Risk Management & Kill Switch | **P0** | `EP-12` | Instrument tick/lot/band only | Synchronous risk gate **before** matching; atomic scoped kill switches |
| 4 | Portfolio, Cash & Position Management | **P0** | `EP-13` | None | Double-entry reservation & `executions`-reconciled net/gross positions & PnL |
| 5 | Post-Trade Processing & Settlement | **P1** | `EP-14` | None | Idempotent `T+1` settlement batches; 3-way reconciliation (`exec == pos == settle`) |
| 6 | L1 & L2 Market Data Distribution | **P1** | `EP-15` | Polling `GET order-book` | Monotonic sequence numbers, delta stream + snapshot resync, zero crossed books |
| 7 | Market Surveillance & Compliance | **P1** | `EP-16` | Append-only `order_events` | Deterministic wash/spoof/cancel-ratio rules; reconstructable audit trail |
| 8 | Execution Analytics (TCA) | **P2** | `EP-17` | None | Arrival slippage, VWAP, spread capture, maker/taker mix (exact scaled math) |
| 9 | Operational Monitoring & Incident Mgmt | **P2** | `EP-18` | Structured logs + health probes | Low-cardinality Prometheus metrics (`p50`/`p95`/`p99`), SLO alerts, incident log |
| 10 | AI Operations Copilot (Read-Only) | **P2** | `EP-19` | None | Strictly read-only/advisory Q&A; zero order, risk, or DB write authority |
| 11 | Agentic AI Engineering Showcase | **P3** | `EP-20` | Playbook `.agents/` + 7 roles | Traceable multi-agent review artifacts, challenge log, human gates, evals |

---

## 3. Detailed Epic Specifications

### `EP-10` — Advanced Order Management System (OMS) [`P0`]
- **Business Purpose:** Upgrade order handling from basic `LIMIT`/`MARKET` to institutional execution controls with explicit priority and trigger semantics.
- **Actors & Permissions:** `TRADER` (submit/amend/cancel own orders); `ADMIN` (read-only oversight); `VIEWER` (no private order access).
- **Business Workflows:**
  1. **Order Amendment (Cancel/Replace):**
     - Reducing `quantity` only → **preserves** `acceptedEngineSeq` (keeps FIFO queue position).
     - Changing `priceTicks` or increasing `quantity` → assigns **new** `acceptedEngineSeq` (loses FIFO priority; moves to back of level).
     - Re-runs pre-trade risk check **before** applying any increase/reprice.
  2. **Time-In-Force Extensions:** `GTC`, `IOC`, `FOK` (all-or-nothing atomically — rolls back staged fills if full qty unavailable), `POST_ONLY` (rejects/cancels if order would cross the spread immediately).
  3. **Conditional Orders (`STOP`, `STOP_LIMIT`):** Held in a separate trigger book (invisible to L2 depth) until last trade price crosses trigger; deterministically activates on the instrument writer thread inside the same `engineSeq` chain.
  4. **Self-Trade Prevention (`STP`):** `CANCEL_TAKER`, `CANCEL_MAKER`, or `CANCEL_BOTH` when taker `trader_id == maker trader_id`.
- **Domain Entities & State Transitions:** Extend `Order` with `version` (optimistic amend guard), `stopPriceTicks`, `stpMode`, `pendingTrigger` flag (or new `UNTRIGGERED` state — requires ADR).
- **API & Persistence:** `PATCH /v1/orders/{orderId}` (amend), new `order_amendments` table (append-only audit of old/new qty, price, priority-kept boolean), new Flyway migration adding columns `stop_price_ticks`, `stp_mode`, `time_in_force`, `amend_count`.
- **Concurrency, Recovery & Security:** Executed strictly inside the single-writer instrument partition; amendments carry `clientAmendId` idempotency key; owner check enforced strictly via session `traderId`.
- **NFRs & Tests:** Zero priority drift after restart recovery; `FOK` leaves book bit-identical when unfilled; property tests prove quantity conservation across amends, `STP`, and stop triggers.

### `EP-11` — Market Operations & Trading Sessions [`P0`]
- **Business Purpose:** Replace the static `ACTIVE`/`HALTED` flag with realistic exchange session phases and deterministic opening/closing auctions.
- **Actors & Permissions:** `ADMIN` (manual halt/resume, schedule override, auction trigger); `TRADER`/`VIEWER` (read session state).
- **Business Workflows:**
  - **Session FSM:** `CLOSED` → `PRE_OPEN` (accept/amend/cancel, **no matching**, publish indicative uncrossing price/volume) → `OPENING_AUCTION` (deterministic cross) → `CONTINUOUS` (normal price-time matching) → `CLOSING_AUCTION` → `CLOSED`. Any live phase may enter `HALTED` or `CIRCUIT_BREAKER`.
  - **Deterministic Uncrossing Algorithm:**
    1. Maximize executable volume across all bid/ask prices.
    2. Break ties by minimizing absolute imbalance (`|bidVol - askVol|`).
    3. Break remaining ties by choosing price closest to previous reference/close price (exact integer midpoint rounded down if equidistant).
    4. Allocate resting orders strictly by price-time priority (`acceptedEngineSeq ASC`).
  - **Halt Semantics:** `HALTED` rejects new aggressive orders (`INSTRUMENT_HALTED`), allows cancellations by default (configurable `allowCancelDuringHalt`), preserves resting book intact, and emits `SESSION_STATE_CHANGED` event.
- **API & Persistence:** `GET /v1/instruments/{symbol}/session`, `POST /v1/admin/instruments/{symbol}/session` (transition with mandatory `reason`), `trading_sessions` & `auction_results` tables.
- **Concurrency & Recovery:** Session transition command runs on the instrument's single-writer thread so no trade races a halt; session state persisted in same ACID transaction as its event.
- **NFRs & Tests:** Auction replay yields bit-identical uncrossing price & fills; circuit breaker triggers deterministically on reference-price collar breach.

### `EP-12` — Pre-Trade Risk Management & Kill Switches [`P0`]
- **Business Purpose:** Enforce institutional capital/operational safeguards synchronously **before** an order can touch the matching engine.
- **Actors & Permissions:** `ADMIN` (configure risk limits, activate/reset kill switches); `TRADER` (view own limits & utilization); `VIEWER` (none).
- **Business Workflows:**
  - **Synchronous Pre-Match Gate (inside writer/service boundary before book mutation):**
    1. Kill switch check (`EXCHANGE` → `INSTRUMENT` → `TRADER` scope).
    2. Max single-order quantity & max notional (`priceTicks * quantity` with `Math.multiplyExact`).
    3. Fat-finger price collar (`±X bps` from reference price for `LIMIT` orders).
    4. Net/gross position limit check (current position + open order exposure + incoming order).
    5. Per-trader order-rate limit (sliding window).
  - **Kill Switch Modes:**
    - `REJECT_NEW_ONLY`: blocks new/increasing orders; allows cancels and risk-reducing orders.
    - `CANCEL_ALL_AND_BLOCK`: atomically cancels all resting orders in scope (`cancelReason = KILL_SWITCH`) and blocks new orders until explicit `ADMIN` reset.
- **API & Persistence:** `risk_limits`, `kill_switches`, `risk_breach_events` tables; `GET /v1/risk/limits/me`, `PUT /v1/admin/risk/limits`, `POST /v1/admin/risk/kill-switches`, `DELETE /v1/admin/risk/kill-switches/{id}`.
- **Concurrency, Recovery & Security:** Risk state recovered from DB before readiness `UP`; kill-switch cancel-all runs per instrument writer thread; `ADMIN` reason required on every override/reset (audit-logged).
- **NFRs & Tests:** Risk checks add `< 50 µs` in-memory overhead target (measured via JMH); concurrent submissions cannot breach a position limit (serialized per trader/instrument reservation).

### `EP-13` — Portfolio, Cash Ledger & Position Management [`P0`]
- **Business Purpose:** Maintain exact simulated cash balances, open-order reservations, positions, and mark-to-market PnL reconciled with executions.
- **Actors & Permissions:** `TRADER` (view own portfolio/positions/ledger); `ADMIN` (view aggregate/trader positions, fund simulated demo cash); `VIEWER` (none).
- **Business Workflows:**
  - **Reservation Accounting:** Accepting a `BUY LIMIT` reserves `priceTicks * qty` in simulated cash; partial fills release maker/taker price-improvement delta; cancels release remaining reserve.
  - **Position Tracking:** Per `(trader_id, instrument_id)`: `netQty` (signed `long`, supports simulated long/short within risk limits), `avgEntryPriceTicks` (scaled integer/BigDecimal), `realizedPnlTicks`, `unrealizedPnlTicks` (computed from mark/last trade).
  - **Double-Entry Ledger:** Append-only `ledger_entries` (`FUNDING`, `RESERVE`, `RELEASE`, `TRADE_CASH`, `TRADE_POSITION`, `SETTLEMENT`) keyed uniquely by `(source_type, source_id, entry_seq)` so retries never double-post.
- **API & Persistence:** `trader_accounts`, `positions`, `ledger_entries` tables; `GET /v1/portfolio`, `GET /v1/portfolio/positions`, `GET /v1/portfolio/ledger` (cursor-paginated), `POST /v1/admin/accounts/{traderId}/fund`.
- **Invariants & Tests:** `SUM(ledger_entries.cash_delta) == available_cash + reserved_cash`; `SUM(executions signed qty) == positions.net_qty`; zero floating-point arithmetic anywhere.

### `EP-14` — Post-Trade Processing & Simulated Settlement [`P1`]
- **Business Purpose:** Model post-execution trade confirmation, `T+1` settlement batches, and end-of-day reconciliation.
- **Actors & Permissions:** `ADMIN` (run/inspect settlement batches, view breaks); `TRADER` (view own confirmations/settlement status).
- **Business Workflows:** Trade capture (`NEW` → `MATCHED` → `SETTLED` / `FAILED`) → idempotent end-of-day batch netting obligations per `(trader_id, instrument_id, settlement_date)` → 3-way reconciliation report (`executions` vs `positions` vs `settlement_legs`).
- **API & Persistence:** `settlement_batches`, `settlement_instructions`, `reconciliation_runs`, `reconciliation_breaks` tables; `POST /v1/admin/settlement/run`, `GET /v1/admin/reconciliation/runs`.
- **Invariants & Tests:** Re-running the same `settlement_date` batch produces zero duplicate entries; synthetic break injection is detected and reported cleanly.

### `EP-15` — Level 1 & Level 2 Market Data Distribution [`P1`]
- **Business Purpose:** Move beyond 2-second polling to institutional sequenced L1 (BBO) and L2 (depth deltas + snapshot resync) market data.
- **Actors & Permissions:** Authenticated `ADMIN`, `TRADER`, `VIEWER`.
- **Business Workflows:** Server-Sent Events (SSE) stream (`GET /v1/instruments/{symbol}/stream`) emitting typed events (`L1_QUOTE`, `L2_DELTA`, `TRADE`, `SESSION_STATUS`) tagged with monotonic `asOfEngineSeq`. Clients detect sequence gaps and resync via `GET /v1/instruments/{symbol}/order-book`.
- **Architecture Gate:** Requires **ADR-0008** (SSE vs WebSocket; bounded per-client send buffer to protect matching thread from slow consumers).
- **NFRs & Tests:** Slow subscriber drops/disconnects without blocking matching writer; sequence gap forces clean snapshot resync.

### `EP-16` — Market Surveillance & Compliance [`P1`]
- **Business Purpose:** Detect abusive synthetic trading patterns deterministically and provide reconstructable regulatory audit timelines.
- **Actors & Permissions:** `ADMIN` / compliance reviewer (`VIEWER` excluded); `TRADER` cannot see other traders' alerts.
- **Business Workflows:** Deterministic rule evaluator over `order_events` & `executions` detecting: (1) **Wash trades** (same trader on buy & sell); (2) **Layering / spoofing proxy** (large non-executing resting orders canceled rapidly after opposing fills); (3) **Excessive cancel-to-trade ratio**; (4) **Rapid price-ramp bursts**. Produces `surveillance_alerts` with severity, evidence `order_id`s, `engine_seq` range, and analyst workflow (`OPEN` → `REVIEWED` → `ESCALATED` / `DISMISSED`).
- **API & Persistence:** `surveillance_rules`, `surveillance_alerts`, `alert_notes` tables; `GET /v1/admin/surveillance/alerts`, `GET /v1/admin/surveillance/orders/{orderId}/timeline`.
- **Invariants & Tests:** Same event log produces identical alerts (deterministic); alert creation runs asynchronously off the writer thread so matching latency is unaffected.

### `EP-17` — Execution Analytics (TCA) [`P2`]
- **Business Purpose:** Quantify execution quality for simulated traders and institutional reviews.
- **Actors & Permissions:** `TRADER` (own metrics); `ADMIN` (aggregate & per-trader).
- **Metrics (exact integer/scaled `BigDecimal`):** Arrival price slippage (bps), VWAP vs execution price, effective/realized spread capture, fill rate, cancel rate, maker-vs-taker volume ratio.
- **API & Persistence:** Read-only SQL aggregations + materialized daily summary table `tca_daily_metrics` (no float math).

### `EP-18` — Operational Monitoring & Incident Management [`P2`]
- **Business Purpose:** Production-grade observability and incident tracking for operators.
- **Scope:** Completes `ET-601` (Micrometer + Prometheus `/actuator/prometheus`), `ET-602` (JMH `benchmarks/`), `ET-603` (load tests), adds operator dashboard metrics, SLO definitions, and `ops_incidents` table (linked to kill switches / recovery events).

### `EP-19` — AI Operations Copilot (Strictly Read-Only / Advisory) [`P2`]
- **Business Purpose:** Showcase practical, safe AI integration for market operations without giving an LLM execution authority.
- **Strict Guardrails:**
  - **Read-only toolset only:** explains surveillance alerts, reconciliation breaks, order event timelines, rejection codes, and session transitions citing exact IDs/`engine_seq`s.
  - **Zero write tools:** cannot place/cancel/amend orders, alter risk limits, disable users, reset kill switches, or execute SQL.
  - **No secret/PII leakage:** prompt inputs strip credentials, session tokens, and hashes.
  - Runs behind an explicit feature flag (disabled by default when no API key is configured).

### `EP-20` — Agentic AI Software Engineering Workflow Showcase [`P3`]
- **Business Purpose:** Make the repository itself a portfolio-grade demonstration of disciplined multi-agent software engineering (not "vibe coding").
- **Scope:** Documented run reports, adversarial review logs, deterministic prompt/eval harness (in `experiments/ai-agent-evaluations/`), PR/ADR evidence templates, and automated CI checks verifying traceability from Story → AC → Code → Test → Review.

---

## 4. Prioritised Implementation Roadmap

| Phase / Priority | Milestones | Epics & Foundation | Exit Gate |
| :--- | :---: | :--- | :--- |
| **Stabilize Baseline (Pre-P0)** | `M4-close`, `M6-close` | `ET-307` (`CancelRaceIT`, `ReplayEquivalenceIT`), manual Chrome verification (`ET-501`–`ET-503`, `ET-806`), `ET-601` Prometheus | Zero unproven `BLOCKED` core correctness tests |
| **P0 — Credible Institutional Core** | `M9` | `EP-10` (Advanced OMS), `EP-11` (Sessions & Auctions), `EP-12` (Pre-Trade Risk & Kill Switch), `EP-13` (Portfolio & Ledger) | ADRs 0006–0007 accepted; invariants proven via IT + property tests; independent review `APPROVE` |
| **P1 — Market Infrastructure** | `M10` | `EP-14` (Settlement & Reconciliation), `EP-15` (L1/L2 SSE Stream), `EP-16` (Surveillance & Audit Timeline) | ADR-0008 accepted; 3-way reconciliation green; slow-consumer isolation proven |
| **P2 — Differentiation & Ops** | `M11` | `EP-17` (TCA Analytics), `EP-18` (Monitoring & Incidents), `EP-19` (Read-Only AI Ops Copilot) | ADRs 0009–0010 accepted; JMH/load baselines recorded; copilot write-isolation verified |
| **P3 — AI Engineering Showcase** | `M12` | `EP-20` (Agentic Evaluation & Provenance Showcase) + `ET-703` (Zero-Cost Deployment) | Full release readiness + verified backup/restore + live HTTPS deployment |

---

## 5. Proposed Architecture Changes

1. **Preserve Modular Monolith (`ADR-0004`):** Add cohesive internal packages under `com.nischay.exchange`:
   - `session` (trading session FSM & deterministic auction uncrossing)
   - `risk` (pre-trade checks, collars, kill switches)
   - `portfolio` (double-entry cash/position reservation ledger)
   - `settlement` (end-of-day batch netting & reconciliation)
   - `marketdata` (sequenced L1/L2 event fan-out via bounded queues/SSE)
   - `surveillance` (async deterministic rule engine over `order_events`)
   - `analytics` (TCA read models)
   - `copilot` (read-only advisory adapter, disabled by default)
2. **Domain & Engine Purity Preserved:** `domain/` remains JDK-only; `engine/` depends only on `domain/` + JDK. New risk/session/ledger orchestration lives in `service/` and the new domain-adjacent packages, executing state changes **inside** the per-instrument single-writer command pipeline when ordering matters (risk reservation, matching, amend, auction cross, kill-switch cancel-all).
3. **Append-Only Schema Evolution:** New migrations start at **`V7__...`**; `V1`–`V6` are never edited.
4. **API Evolution:** All additive fields/endpoints remain under `/v1`; any breaking change to existing order response shapes or numeric serialization requires `/v2` + ADR.

---

## 6. New ADRs Requiring Human Approval

*(All `Proposed` — none created or accepted until approved.)*

| ADR | Decision | Key Trade-off |
| :--- | :--- | :--- |
| **`ADR-0006`** | Order Amendment, TIF (`IOC`/`FOK`/`POST_ONLY`), Stop Triggers & STP Semantics | Slightly richer `Order` state machine vs. institutional realism & deterministic priority |
| **`ADR-0007`** | Synchronous Pre-Trade Risk Gate & Double-Entry Reservation Ledger | Single-DB-transaction atomicity vs. added per-command SQL cost (measure via JMH!) |
| **`ADR-0008`** | Market Data Streaming: SSE vs. WebSocket | SSE is unidirectional, HTTP/2-friendly, trivial behind Caddy vs. bidirectional WS |
| **`ADR-0009`** | Async Surveillance & TCA Processing Off the Matching Thread | Protects matching tail latency vs. eventual consistency of alerts/analytics |
| **`ADR-0010`** | AI Operations Copilot Read-Only Sandbox & Feature-Flag Isolation | Zero execution risk & zero mandatory vendor key vs. advisory-only scope |
| **`ADR-0011`** | Trading Session FSM & Deterministic Uncrossing Auction Algorithm | Clear tie-break math & halt safety vs. increased test matrix |

---

## 7. AI Agent Engineering Workflow Design (7 Distinct Roles)

Every non-trivial story flows through **adversarial multi-role verification** — agents **cannot** self-approve, silently alter ADRs/API contracts/schemas, or mark a story `DONE` without executed evidence.

| Role | Primary Responsibility | Allowed Actions | Forbidden Actions | Required Evidence / Handoff |
| :--- | :--- | :--- | :--- | :--- |
| **1. Product Analyst** | Refine requirements, edge cases, financial rules, stories & ACs | Edit backlog drafts, flag spec gaps | Write app code, alter approved ADRs | Story + Given/When/Then ACs + explicit non-goals |
| **2. Software Architect** | Design boundaries, invariants, schemas, API contracts, ADRs | Propose ADRs, update `SYSTEM_DESIGN` draft | Implement feature code unilaterally | Updated design/ADR + trade-offs + migration plan |
| **3. Implementation Agent** | Implement strictly one approved story at a time | Edit scoped `src/main` & `src/test` files | Change ADRs/API/schema silently, weaken tests, commit/push | Minimal diff + self-check against every AC |
| **4. Test Engineer** | Author/run unit, property, Concurrency, IT & regression tests | Add/extend tests, run Maven/Vite/Testcontainers | Fake results, skip failing tests | Actual executed command outputs & invariant coverage |
| **5. Security Reviewer** | Challenge auth, RBAC, IDOR, CSRF, injection, secret hygiene | Read-only audit + report findings | Modify code to hide findings | Severity-ranked findings (`Critical`/`High`/`Medium`/`Low`) |
| **6. Performance Reviewer** | Check allocations, SQL plans, lock/queue contention, tail latency | Read-only audit + run JMH/load tests | Optimize without measurement | Benchmark/EXPLAIN evidence + bottleneck ranking |
| **7. Release Reviewer** | Final Go/No-Go gate, migration safety, rollback & ops readiness | Read-only checklist + verify CI/validation | Mark `DONE` with unresolved `High`/missing ITs | Go/No-Go report + exact next approval gate |

### Mandatory Human Approval Gates

1. **Gate 1 — Architecture & Contract Gate:** Approve new ADRs, `API_SPEC` changes, and Flyway migration plans before coding.
2. **Gate 2 — Risk / Security / Financial Invariant Gate:** Approve any change to matching priority, risk limits, kill switches, auth/RBAC, or ledger accounting.
3. **Gate 3 — Milestone Acceptance Gate:** Approve closing `BLOCKED` / `DONE` statuses based on real test evidence and independent review verdicts.
4. **Gate 4 — Git & Deployment Gate:** Explicit approval before `git commit`, `git push`, cloud provisioning, or production release.

---

## 8. Risks, Dependencies & Critical Path

| Risk | Severity | Mitigation |
| :--- | :---: | :--- |
| **Building P0 features on top of unverified `ET-307` concurrency tests** | **High** | Complete `CancelRaceIT` & `ReplayEquivalenceIT` **first** before starting `EP-10`. |
| **Pre-trade risk + ledger hurting single-writer throughput** | **High** | Benchmark baseline before `EP-12`/`EP-13` (JMH + load test); keep SQL batch-friendly inside one transaction. |
| **Scope explosion (11 capabilities at once)** | **High** | Strictly ship one milestone (`M9` → `M10` → `M11` → `M12`) and one READY story at a time. |
| **Cross-trader risk/cash race conditions** | **Critical** | Single-writer per instrument covers order/book; trader cash/position locks ordered deterministically (`ORDER BY trader_id`) to prevent deadlocks. |
| **Floating-point leakage in TCA / PnL / auctions** | **Medium** | Enforce `ArchitectureBoundaryTest` + code review checks banning `float`/`double` for financial quantities/prices. |
| **Slow SSE client blocking matching loop** | **Medium** | Bounded ring/queue per subscriber; disconnect slow readers immediately; never block writer thread on I/O. |
| **AI Copilot leaking data or gaining write access** | **High** | Separate read-only repository interface, strict prompt redaction, disabled by default without opt-in key. |
| **Always Free ARM64 VM memory/CPU limits** | **Medium** | Keep modular monolith (no Kafka/Redis); profile heap & PostgreSQL memory under `EP-18` before cloud rollout. |

**Critical Path:** `ET-307` (M4 close) → `ADR-0006/0007/0011` approval → `EP-10` (OMS) + `EP-11` (Sessions) → `EP-12` (Risk/Kill Switch) + `EP-13` (Portfolio/Ledger) → `EP-14` (Settlement/Recon) → `EP-15` (L1/L2 SSE) & `EP-16` (Surveillance) → `EP-17`/`EP-18`/`EP-19` → `EP-20` & `ET-703`.
