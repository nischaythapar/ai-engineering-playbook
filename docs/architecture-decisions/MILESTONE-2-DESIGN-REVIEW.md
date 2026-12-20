# Independent Engineering Design Review — Pre-Milestone 2

- **Reviewer Role:** Principal Engineer (Independent, adversarial review — did not author original specs)
- **Date:** 2026-12-20
- **Scope:** Read-only review of `AGENTS.md`, `PRD.md`, `SYSTEM_DESIGN.md`, `DOMAIN_MODEL.md`, `API_SPEC.md`, `TEST_STRATEGY.md`, `PERFORMANCE_PLAN.md`, `SECURITY_THREAT_MODEL.md`, `ADR-0001`–`ADR-0005`, and `V1__initial_schema.sql` / `V2__seed_fictional_instruments.sql`.
- **Code / Spec Changes Made:** None (review deliverable only).

---

## Executive Summary

The overall architectural direction for v1 — **modular monolith, pure-Java matching core, single-writer per instrument, integer tick/lot arithmetic, single-transaction PostgreSQL commit, and deferred Kafka/Redis/microservices** — is sound and avoids premature distributed complexity.

However, several concrete **specification contradictions, missing invariants, and subtle recovery/precision edge cases** exist across `PRD.md`, `DOMAIN_MODEL.md`, `API_SPEC.md`, and `V1__initial_schema.sql`. Fixing these **before** writing Milestone 2 domain classes will prevent rework in Milestones 3–5.

**Final Recommendation: `APPROVE WITH CHANGES`**

---

## Findings Summary

| ID | Severity | Area | Summary | Spec Change Needed? |
| :--- | :--- | :--- | :--- | :---: |
| F-01 | **Critical** | Lifecycle / Persistence | `UNKNOWN_INSTRUMENT` rejection cannot be persisted (`NOT NULL` FK on `orders.instrument_id`), and `REJECTED` orders violate the stated global conservation formula | Yes |
| F-02 | **High** | Order Lifecycle | `NEW` vs `OPEN` ambiguity and `CANCELED` vs `CANCELLED` spelling drift | Yes (clarify) |
| F-03 | **High** | Financial Precision | Tick alignment rule (`priceTicks % tickSize` vs `(priceTicks - minPrice) % tickSize`) and `long`/JS overflow guards unspecified | Yes |
| F-04 | **High** | Execution Semantics | Random `UUID` `trade_id` / `order_id` contradicts "bit-identical replay" claim | Yes |
| F-05 | **High** | Domain Design | `OrderBook` / `PriceLevel` package placement conflicts between `SYSTEM_DESIGN.md` and Milestone 2 brief | Yes (clarify) |
| F-06 | **High** | Execution / API | Cancel endpoint lacks retry idempotency on ambiguous network timeouts | Yes (decide policy) |
| F-07 | **Medium** | Market Orders | Implicit TIF (`GTC` / `IOC`) unmodeled; `UNFILLED_REMAINDER` missing from reason enum; `MARKET` never-resting invariant implicit | Yes |
| F-08 | **Medium** | Price-Time Priority | Cancel-and-replace / amend priority-loss policy not explicitly stated | Yes (clarify) |
| F-09 | **Medium** | Persistence & Recovery | `accepted_engine_seq` immutability during partial fills is not flagged as a hard recovery invariant | Yes |
| F-10 | **Medium** | Concurrency | Shared HikariCP pool allows read queries to starve single-writer DB commit threads across instruments | Yes (config note) |
| F-11 | **Medium** | Persistence & Recovery | `REJECTED` orders consuming `engineSeq` mix invalid ingress requests into the matching sequence stream | Yes (decide policy) |
| F-12 | **Low** | Persistence | `order_events.payload_json` lacks an explicit `schema_version` field for future replay evolution | Recommended |
| F-13 | **Low** | Execution / Surveillance | `executions` omits `buyer_trader_id` / `seller_trader_id` or `is_self_trade` (acceptable for v1, document cost) | Optional |

---

## Detailed Review by Area

### 1. Order Lifecycle

States referenced in specs vs. prompt:
- **Existing specs (`DOMAIN_MODEL.md`, `V1__initial_schema.sql`):** `NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`.
- **Prompt asked to consider:** `NEW`, `OPEN`, `PARTIALLY_FILLED`, `FILLED`, `CANCELLED`, `REJECTED`.

#### Finding F-01 (`Critical`) — `REJECTED` Contradicts Both Conservation Formula and DB Foreign Key
- **Problem:**
  1. `DOMAIN_MODEL.md` line 57 states `original_qty == filled_qty + remaining_qty + canceled_qty` "for **every** persisted order," yet line 63 (and `V1__initial_schema.sql` line 50) defines `REJECTED` as `filled_qty = 0 AND remaining_qty = 0 AND canceled_qty = 0` (leaving `original_qty > 0`).
  2. `PRD.md` FR-ORD-5 says valid-JSON domain rejections are persisted as `REJECTED`, and `DOMAIN_MODEL.md` includes `UNKNOWN_INSTRUMENT` in `RejectReason`. Yet `orders.instrument_id` is `BIGINT NOT NULL REFERENCES instruments(instrument_id)` — an unknown symbol **cannot** be inserted into `orders`.
  3. `API_SPEC.md` does not specify whether an idempotent replay of a persisted `REJECTED` order returns `200 OK` (`Idempotent-Replay: true`) or `422 Unprocessable Entity` (`Idempotent-Replay: true`).
- **Why it matters:** Milestone 2 domain invariants and Milestone 4 DB writes will immediately crash or contradict each other on `REJECTED` orders.
- **Recommended resolution:**
  - Scope the conservation invariant explicitly: `original_qty == filled_qty + remaining_qty + canceled_qty` holds for all **accepted** orders (`status != 'REJECTED'`); `REJECTED` orders strictly enforce `filled_qty = 0, remaining_qty = 0, canceled_qty = 0`.
  - Rule that `UNKNOWN_INSTRUMENT` is rejected at the service/API boundary with `404 INSTRUMENT_NOT_FOUND` (not persisted in `orders`), removing it from persisted-rejection semantics.
  - Specify that idempotent replay of a persisted `REJECTED` order returns `422` (matching the original status code) with `Idempotent-Replay: true` and the original `orderId`/`reasonCode`.
- **Spec change needed?** **Yes** (`PRD.md`, `DOMAIN_MODEL.md`, `API_SPEC.md`).

#### Finding F-02 (`High`) — `NEW` vs `OPEN` Redundancy & `CANCELED` Spelling
- **Problem:** Including both `NEW` and `OPEN` creates an ambiguous state because the single-writer engine accepts and books/matches orders synchronously — there is no intermediate "accepted-but-not-yet-on-book" state exposed to callers. Additionally, `CANCELLED` (UK) vs `CANCELED` (US) must never mix.
- **Why it matters:** Redundant states produce unreachable branches, inconsistent API filters, and brittle SQL checks.
- **Recommended resolution:**
  - Keep **5 mutually exclusive states** (`NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`).
  - Document explicitly: **active/open orders** = `status IN ('NEW', 'PARTIALLY_FILLED')`; `NEW` means accepted and resting on the book with `filledQty == 0`.
  - Standardize on US spelling **`CANCELED`** (already used in `V1__initial_schema.sql`, `DOMAIN_MODEL.md`, and `API_SPEC.md`).
- **Spec change needed?** **Yes** (add explicit one-line glossary note).

#### Complete Valid Order State Transitions

| From | To | Trigger | Allowed Order Types | Guard |
| :--- | :--- | :--- | :--- | :--- |
| *(none)* | `REJECTED` | Domain validation failure (known instrument) | `LIMIT`, `MARKET` | Never enters book; terminal |
| *(none)* | `NEW` | Accepted, 0 fills | `LIMIT` only | `remaining == original`, enters book |
| *(none)* | `PARTIALLY_FILLED` | Accepted, `0 < filled < original` | `LIMIT` only | Rests remainder on book |
| *(none)* | `FILLED` | Accepted, `filled == original` | `LIMIT`, `MARKET` | Terminal |
| *(none)* | `CANCELED` | Accepted, unfilled remainder canceled | `MARKET` only | `remaining == 0`, `canceled > 0`; terminal |
| `NEW` | `PARTIALLY_FILLED` | Partial fill as maker | `LIMIT` only | `0 < filled < original`, keeps `acceptedEngineSeq` |
| `NEW` | `FILLED` | Full fill as maker | `LIMIT` only | `filled == original`, removed from book; terminal |
| `NEW` | `CANCELED` | Cancel command | `LIMIT` only | `canceled == original`, removed from book; terminal |
| `PARTIALLY_FILLED` | `PARTIALLY_FILLED` | Additional partial fill as maker | `LIMIT` only | `filled` strictly increases; keeps `acceptedEngineSeq` |
| `PARTIALLY_FILLED` | `FILLED` | Final fill as maker | `LIMIT` only | `filled == original`, removed from book; terminal |
| `PARTIALLY_FILLED` | `CANCELED` | Cancel command | `LIMIT` only | `canceled == prevRemaining`, preserves `filled`; terminal |

*(Terminal states `FILLED`, `CANCELED`, `REJECTED` have **zero** valid outgoing transitions. `MARKET` orders can **never** occupy `NEW` or `PARTIALLY_FILLED`.)*

---

### 2. Quantity Conservation

For every accepted order (`status != 'REJECTED'`):
```text
originalQty == filledQty + remainingQty + canceledQty
```
- **Partial fill (`deltaQty`):** `filledQty += deltaQty`, `remainingQty -= deltaQty`, `canceledQty` unchanged. Enforce `0 < deltaQty <= remainingQty` and `Math.addExact` against overflow.
- **Cancel (on `NEW` or `PARTIALLY_FILLED`):** `canceledQty = remainingQty`, `remainingQty = 0`, `filledQty` unchanged.
- **Full fill:** `remainingQty == 0`, `canceledQty == 0`, `filledQty == originalQty`.
- **Rejection:** Does **not** participate in matching or book liquidity; `filledQty = remainingQty = canceledQty = 0`.
- **Cross-order conservation (book/exchange level):** `sum(buy.filledQty) == sum(sell.filledQty) == sum(execution.quantity)` across all orders and executions for an instrument.

---

### 3. Price-Time Priority

- **Ordering rule:**
  - Bids: highest `priceTicks` first; ties broken by lowest `acceptedEngineSeq`.
  - Asks: lowest `priceTicks` first; ties broken by lowest `acceptedEngineSeq`.
- **Equal timestamps:** Wall-clock timestamps (`Instant`) **must never** participate in priority ordering. Two orders created in the same nanosecond (or during a backwards NTP clock step) are still ordered strictly by `acceptedEngineSeq`.
- **Insertion ordering:** Every resting `LIMIT` order appends to the **tail** of its `PriceLevel` FIFO queue with strictly increasing `acceptedEngineSeq`.

#### Finding F-08 (`Medium`) — Cancel-and-Replace / Priority Loss Not Stated
- **Problem:** Neither `PRD.md` nor `API_SPEC.md` explicitly states whether order modification/amend exists in v1 or what happens to FIFO queue position if a trader cancels and re-submits.
- **Why it matters:** Real exchanges distinguish quantity-reduction (keeps priority) from price change / qty increase (loses priority). Ambiguity invites accidental assumptions.
- **Recommended resolution:** Explicitly state in `PRD.md`: **no in-place amend/replace in v1**. Canceling and re-submitting creates a new `orderId`, new `clientOrderId`, and new higher `acceptedEngineSeq` (always loses time priority, even at the same price or smaller quantity).
- **Spec change needed?** **Yes** (one paragraph in `PRD.md` Non-Goals / `FR-ORD`).

#### Finding F-09 (`Medium`) — `accepted_engine_seq` Immutability During Partial Fills
- **Problem:** `DOMAIN_MODEL.md` defines both `accepted_engine_seq` and `last_engine_seq` on `orders`, and recovery queries `ORDER BY accepted_engine_seq`. If an implementation accidentally updates `accepted_engine_seq` when partially filling a maker order, crash recovery will **silently push that maker to the back of the FIFO queue**.
- **Why it matters:** Subtle fairness/determinism bug that only surfaces after a restart.
- **Recommended resolution:** Make `acceptedEngineSeq` immutable after order acceptance in both the `Order` Java class and the persistence `UPDATE` statement (never include it in the `SET` clause). Add a restart test verifying FIFO order after a maker partial fill.
- **Spec change needed?** **Yes** (document immutability rule in `DOMAIN_MODEL.md`).

---

### 4. Market Order Semantics

#### Finding F-07 (`Medium`) — Implicit Time-in-Force & Missing `UNFILLED_REMAINDER` Code
- **Problem:** `DOMAIN_MODEL.md` uses `GTC` behavior for `LIMIT` and `IOC`-style remainder cancellation for `MARKET`, and references cancel reason `UNFILLED_REMAINDER`, yet:
  1. There is no `TimeInForce` enum (`GTC`, `IOC`) in the domain model.
  2. `UNFILLED_REMAINDER` is missing from the `RejectReason` table (which conflates rejection reasons with cancel reasons).
- **Why it matters:** Conflating rejection reasons and cancel reasons obscures error analytics and makes v2 (`FOK`, `IOC` limit, `DAY`) harder to add cleanly.
- **Recommended resolution:**
  - Introduce `TimeInForce` (`GTC` default/required for `LIMIT`; `IOC` required/forced for `MARKET` in v1).
  - Document the three `MARKET` scenarios explicitly:
    1. **No liquidity:** Accepted → `CANCELED` (`filled=0, remaining=0, canceled=original`, reason `NO_LIQUIDITY`).
    2. **Partial liquidity:** Matches available levels → remaining qty canceled → `CANCELED` (`0 < filled < original, remaining=0, canceled=original-filled`, reason `UNFILLED_REMAINDER`).
    3. **Full liquidity:** Matches completely → `FILLED` (`filled=original, remaining=0, canceled=0`).
  - Split `RejectReason` (pre-book validation failures) from `CancelReason` (`USER_REQUESTED`, `NO_LIQUIDITY`, `UNFILLED_REMAINDER`).
- **Spec change needed?** **Yes** (`DOMAIN_MODEL.md`).

---

### 5. Concurrency

- **Review of single-writer per instrument (`ADR-0001`):** Strong, correct design. Complete thread confinement eliminates intra-instrument check-then-act races and guarantees monotonic `engineSeq` assignment by arrival order into each instrument's bounded `ArrayBlockingQueue`.
- **Cancel races:** Both submit and cancel enter the exact same per-instrument queue. Serialization order defines truth: cancel-before-match removes the order; match-before-cancel fills it first and returns `409 ORDER_NOT_CANCELABLE` (or partial cancel of remainder).
- **Multi-instrument independence:** Instruments do **not** share mutable order books, queues, or sequence numbers — `ACME`, `NOVA`, and `KITE` process in parallel across independent writer threads.

#### Finding F-10 (`Medium`) — Shared Connection Pool Starvation Risk
- **Problem:** All instrument writer threads share one HikariCP pool (`maximum-pool-size: 16`) with HTTP read queries (`GET /orders/{id}`, `GET /trades`). A read burst can exhaust connections and stall synchronous matching commits on **every** instrument simultaneously.
- **Why it matters:** Breaks the claimed isolation between instruments under load.
- **Recommended resolution:** Document the sizing rule in `SYSTEM_DESIGN.md` / `PERFORMANCE_PLAN.md`: reserve capacity for writer threads (e.g., separate small dedicated write pool or strict `max-pool-size >= writerCount + readBudget` + short read query timeouts) once Milestone 4/7 load testing begins.
- **Spec change needed?** **Yes** (operational note in `SYSTEM_DESIGN.md`).

---

### 6. Financial Precision

#### Finding F-03 (`High`) — Tick Alignment Rule & Overflow Guards Underspecified
- **Problem:**
  1. `DOMAIN_MODEL.md` requires `priceTicks` "aligned to `instrument.tickSizeTicks`" without specifying whether alignment is `priceTicks % tickSizeTicks == 0` or `(priceTicks - minPriceTicks) % tickSizeTicks == 0`.
  2. `Math.addExact` / `Math.multiplyExact` overflow protection is not specified for `filledQty + remainingQty`, `totalLevelQty` aggregation, `spreadTicks`, or notional calculations.
  3. `V1__initial_schema.sql` allows `BIGINT` values exceeding JavaScript's `Number.MAX_SAFE_INTEGER` (`9_007_199_254_740_991`), which silently lose precision in JSON if parsed by a TypeScript frontend (Milestone 6).
- **Why it matters:** Silent precision loss or signed `long` wraparound breaks conservation invariants and corrupts book depth.
- **Recommended resolution:**
  - Specify `(priceTicks - minPriceTicks) % tickSizeTicks == 0` (and enforce `minPriceTicks % tickSizeTicks == 0` on `Instrument` construction so both formulas agree!).
  - Enforce `Math.addExact` on `PriceLevel.totalQty` and `Order` filled/canceled updates; enforce `maxPriceTicks <= 9_007_199_254_740_991L` and `maxQuantity <= 9_007_199_254_740_991L` in `Instrument` (or serialize as strings in v2).
  - Add a pure `PriceFormatter` / `TickConverter` boundary helper (`BigDecimal` with exact `tickScale` and `RoundingMode.UNNECESSARY`, rejecting fractional sub-tick inputs) for any decimal↔tick conversion at API/UI boundaries. Never use `float`/`double`.
- **Spec change needed?** **Yes** (`DOMAIN_MODEL.md`, `API_SPEC.md`).

---

### 7. Execution Semantics

- **Execution price:** Maker (resting) order's `priceTicks` — correctly defined in `PRD.md` and `DOMAIN_MODEL.md`.
- **Partial executions:** Each maker match generates one distinct `Execution` record with `(engineSeq, fillIndex)` incrementing `fillIndex = 0, 1, 2, ...` inside that single command's `engineSeq`.
- **Duplicate executions:** Prevented by single-writer confinement + DB `UNIQUE (instrument_id, engine_seq, fill_index)`.

#### Finding F-04 (`High`) — Random UUIDs Break "Bit-Identical Replay" Claim
- **Problem:** `AGENTS.md`, `PRD.md`, and `DOMAIN_MODEL.md` promise "bit-identical" replay output, yet `orders.order_id` and `executions.trade_id` are `UUID`s with no deterministic generation contract. If generated via `UUID.randomUUID()` inside the engine, replaying the same command log produces different `trade_id`s every run.
- **Why it matters:** Makes replay-equality assertions fragile unless ID generation or equality semantics are defined up front.
- **Recommended resolution:** Either inject an ID generator (`TradeIdGenerator`) into the engine and derive replayable IDs deterministically (e.g., `UUID.nameUUIDFromBytes((instrumentId + ":" + engineSeq + ":" + fillIndex).getBytes(UTF_8))`), **or** explicitly define replay equivalence on business identity `(instrumentId, engineSeq, fillIndex, buyOrderId, sellOrderId, priceTicks, quantity, executedPrice)`.
- **Spec change needed?** **Yes** (`DOMAIN_MODEL.md`).

#### Finding F-06 (`High`) — Cancel Request Retry Idempotency
- **Problem:** `POST /v1/orders/{orderId}/cancel` returns `409 ORDER_NOT_CANCELABLE` on repeated cancels. If a trader's cancel succeeded server-side, the HTTP response timed out, and the client retries, it receives `409` instead of distinguishing "my retry succeeded" from "someone/matching already filled it."
- **Why it matters:** Standard electronic-trading client retry hazard.
- **Recommended resolution:** Either document this explicitly as a **v1 accepted simplification** (client must call `GET /v1/orders/{orderId}` after `409` to inspect terminal state), or add an optional `Idempotency-Key` header in Milestone 5.
- **Spec change needed?** **Yes** (clarify in `API_SPEC.md`).

#### Finding F-13 (`Low`) — Self-Trade Visibility in `executions`
- **Problem:** `PRD.md` allows self-matching in v1; `executions` enforces `buy_order_id <> sell_order_id` (different orders, OK even if same trader), but stores no trader IDs or `is_self_trade` flag.
- **Why it matters:** Future STP/analytics requires joining `orders` twice.
- **Recommended resolution:** Acceptable for v1; keep schema lean now and note the join cost for future surveillance/analytics features.
- **Spec change needed?** No (optional note).

---

### 8. Domain Design & Package Boundaries

#### Finding F-05 (`High`) — `OrderBook` / `PriceLevel` Package Ownership Drift
- **Problem:** `SYSTEM_DESIGN.md` places `OrderBook` and `PriceLevel` inside `engine`, while the Milestone 2 brief groups them under "Domain model" alongside `Instrument`, `Order`, `OrderSide`, `OrderType`, `OrderStatus`, `Execution`.
- **Why it matters:** Ambiguous ownership leads to mixing mutable operational collections (`TreeMap`, `ArrayDeque`, order index) with pure immutable value types.
- **Recommended resolution:** Keep the clean split established by `SYSTEM_DESIGN.md` and enforced by `ArchitectureBoundaryTest`:
  - **`com.nischay.exchange.domain` (pure JDK):** immutable value objects, enums, and domain entities (`Symbol`, `OrderId`, `TradeId`, `PriceTicks`, `Quantity`, `OrderSide`, `OrderType`, `TimeInForce`, `OrderStatus`, `RejectReason`, `CancelReason`, `EventType`, `Instrument`, `Order`, `Execution`, `BookLevelSnapshot`, `OrderBookSnapshot`).
  - **`com.nischay.exchange.engine` (pure JDK + `domain`):** mutable single-writer structures (`PriceLevel`, `OrderBook`, and in Milestone 3: `MatchingEngine`, command/result records, reversible delta).
  - *State transitions:* Owned by `Order` (package-private/explicit domain methods like `applyFill(long qty, long engineSeq, Instant now)`, `cancel(CancelReason reason, long engineSeq, Instant now)` — **no public setters**).
  - *Constructor invariants:* Value objects (`PriceTicks > 0`, `Quantity > 0`, `Symbol` regex, `Instrument` band/tick/lot consistency).
  - *Aggregate/engine-level invariants:* Cross-entity rules (instrument active status, tick/lot alignment against instrument, `bestBid < bestAsk`, FIFO monotonicity, duplicate `clientOrderId`, trade balance).
- **Spec change needed?** **Yes** (clarify in Milestone 2 kickoff / `DOMAIN_MODEL.md`).

---

### 9. Persistence & Recovery

- **Verdict:** The domain design **cleanly supports** ADR-0003's single-transaction PostgreSQL persistence and deterministic recovery **without** premature event sourcing or distributed brokers — provided Findings **F-01**, **F-04**, and **F-09** are fixed.
- **Critical recovery requirement:** Rebuilding `OrderBook` from `orders WHERE status IN ('NEW','PARTIALLY_FILLED') ORDER BY accepted_engine_seq ASC` only reproduces FIFO priority if `accepted_engine_seq` is strictly immutable and `remaining_qty` reflects all prior partial fills.

#### Finding F-11 (`Medium`) — `REJECTED` Orders Consuming `engineSeq`
- **Problem:** `DOMAIN_MODEL.md` pseudocode increments `engineSeq = lastEngineSeq + 1` even for rejected commands.
- **Why it matters:** Mixes invalid/rejected ingress attempts into the matching engine's monotonic sequence numbers; complicates debugging gaps in execution/book-depth sequences.
- **Recommended resolution:** Either (a) keep `last_engine_seq` strictly for **accepted** matching/cancel commands and allow `orders.last_engine_seq` to be `NULL` for `REJECTED` orders, or (b) explicitly document that `engineSeq` sequences *all persisted commands including rejections*. Recommend **(b)** for simplicity in v1 (keeps existing `V1` `NOT NULL` constraint unchanged) OR **(a)** if you want clean gap-free book-delta sequences later for WebSocket market data.
- **Spec change needed?** **Yes** (explicit choice recorded in `DOMAIN_MODEL.md`).

#### Finding F-12 (`Low`) — `order_events.payload_json` Schema Evolution
- **Problem:** No `schema_version` field is specified inside `payload_json`.
- **Recommended resolution:** Include `"schemaVersion": 1` in every serialized event payload starting in Milestone 4.
- **Spec change needed?** Recommended (low urgency).

---

### 10. Missing Test Cases (Beyond Current `TEST_STRATEGY.md`)

Add these explicit cases across Milestones 2–5:

1. **Invalid state transitions (Unit):** Attempt `FILLED -> CANCELED`, `FILLED -> PARTIALLY_FILLED`, `CANCELED -> FILLED`, `CANCELED -> PARTIALLY_FILLED`, `REJECTED -> NEW`, `REJECTED -> CANCELED`, `applyFill(0)`, `applyFill(-1)`, `applyFill(remaining + 1)`.
2. **Quantity conservation boundaries (Unit + Property):** Partial fill reducing `remaining` to exactly `1`, then final fill to `0`; cancel immediately after partial fill; market order filling across 10 levels with 1 lot remaining canceled (`UNFILLED_REMAINDER`).
3. **Arithmetic overflow & JS safe-int boundaries (Unit):** `filledQty + deltaQty` near `Long.MAX_VALUE`; `PriceLevel.totalQty` summing large orders; `Instrument` rejecting `minPriceTicks > maxPriceTicks`, `tickSizeTicks <= 0`, `lotSize <= 0`, `minPriceTicks % tickSizeTicks != 0`, or values above `9_007_199_254_740_991L`.
4. **Instrument-specific tick & lot alignment (Unit):** `NOVA` (`tickScale=2, tickSize=5`) accepting `505` and rejecting `503`; `KITE` (`tickScale=3, lotSize=10`) accepting `20` and rejecting `15`; `PriceTicks` decimal converter rejecting sub-tick inputs (`10.005` on scale `2`).
5. **Equal-timestamp FIFO tie-breaking (Unit):** Inject a fixed `Clock` returning the **same `Instant`** for 5 resting orders at the same price; verify strict FIFO fill order by `acceptedEngineSeq`.
6. **Priority immutability & cancel-resubmit loss (Unit):** Maker A (`seq=1`, qty `100`) partially filled for `20` stays ahead of Maker B (`seq=2`); canceling Maker A and resubmitting Maker C at the same price places C **behind** Maker B.
7. **Market order never rests (Property):** Across 1,000 random jqwik command sequences, assert zero `MARKET` orders ever appear in `OrderBook` or hold `NEW`/`PARTIALLY_FILLED` status.
8. **`UNKNOWN_INSTRUMENT` rejection (API/Service):** Confirm `404` returned and zero row inserted into `orders`.
9. **Rejected order idempotent replay (Integration):** Submit invalid price (`422`), replay identical payload → returns `422` + `Idempotent-Replay: true` + same `orderId`; replay with changed price → `409 IDEMPOTENCY_PAYLOAD_MISMATCH`.
10. **Self-match behavior (Unit + Integration):** Same `traderId` submits opposing crossing orders (`orderId A != orderId B`) → verify deterministic match succeeds without violating `buy_order_id <> sell_order_id`.
11. **Accepted sequence immutability across restart (Integration):** Maker partially filled, server restarted from PostgreSQL → verify maker retains original FIFO slot ahead of newer resting orders at the same price.
12. **Replay determinism on IDs & snapshots (Property):** Run identical command sequence through two fresh engines; assert identical `trade_id`s (if deterministic), `engineSeq`, `fillIndex`, prices, quantities, and final `OrderBookSnapshot`.
13. **Concurrent cancel-vs-fill with same-trader retry (Concurrency):** Simulate timeout retry of `cancel` after server success; assert deterministic state without negative `remainingQty`.
14. **Multi-instrument isolation (Concurrency):** Flood `ACME` queue to `429` saturation while submitting orders to `NOVA`; verify `NOVA` continues accepting and matching cleanly.

---

## Final Recommendation

### **`APPROVE WITH CHANGES`**

Do **not** redesign from scratch — the core architecture is strong and appropriately minimal. Before implementing **Milestone 2**, please confirm which resolutions you want applied for the open design decisions:

1. **F-01:** Scope conservation formula to accepted orders (`status != 'REJECTED'`), return `404` (unpersisted) for `UNKNOWN_INSTRUMENT`, and return `422` + `Idempotent-Replay: true` for replayed persisted rejections.
2. **F-02:** Confirm 5 states (`NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`) with no redundant `OPEN` state and US spelling `CANCELED`.
3. **F-04:** Choose deterministic `trade_id` generation vs. excluding random surrogate UUIDs from replay equality.
4. **F-05:** Confirm `domain` = pure immutable model + `Order` transitions; `engine` = mutable `OrderBook` / `PriceLevel` / `MatchingEngine`.
5. **F-07 & F-11:** Confirm adding `TimeInForce` (`GTC`/`IOC`) + `CancelReason` enum, and whether `REJECTED` orders consume `engineSeq`.
