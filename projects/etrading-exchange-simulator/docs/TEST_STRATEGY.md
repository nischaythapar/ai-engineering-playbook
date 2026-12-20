# Test Strategy — eTrading Exchange Simulator

**Status:** Proposed (v1.0)
**Goal:** Prove exchange correctness, determinism, idempotency, concurrency safety, and crash recovery — not chase vanity line-coverage numbers.

---

## 1. Test Pyramid & Frameworks

| Layer | Tools | Docker Required | Focus |
| :--- | :--- | :---: | :--- |
| Unit (`engine` & `domain`) | JUnit 5, AssertJ | No | Value objects, state transitions, price-time priority, partial fills, cancels |
| Property-based | jqwik | No | Random command sequences verifying exchange invariants after every step |
| API / Slice | `@WebMvcTest`, MockMvc | No | Bean Validation, `ProblemDetail` shapes, headers, status codes |
| Persistence & Recovery Integration | `@SpringBootTest`, Testcontainers (PostgreSQL 16) | Yes | Flyway migrations, DB `CHECK`/`UNIQUE` constraints, atomic commit, startup rebuild, cursor pagination |
| Concurrency & Race Harness | JUnit 5 + `CountDownLatch` + `ExecutorService` | Yes (for full stack) | Concurrent submits, duplicate `clientOrderId` races, cancel-vs-match races, backpressure |
| Failure Injection & Replay | Testcontainers + fault-injecting wrapper | Yes | Forced rollback leaves zero ghost orders; ambiguous commit triggers partition reload; event-log replay equivalence |

*(Note: When Docker is unavailable in a local environment, unit + property + slice tests run via `mvn test`, and Testcontainers tests must be reported explicitly as **skipped/not run** — never counted as passed.)*

---

## 2. Critical Scenario Matrix

### 2.1 Deterministic Matching & Partial Fills (Unit)
- Empty book `LIMIT` order rests as `NEW`; updates `bestBid` / `bestAsk` / `spread`.
- Exact single fill (`BUY 100 @ 100` vs. `SELL 100 @ 100`) → both `FILLED`, empty level removed.
- Price improvement: `LIMIT BUY @ 105` against resting `ASK @ 100` executes at `100` (maker price).
- Maker partial fill: `BUY 40 @ 100` vs. resting `SELL 100 @ 100` → taker `FILLED`, maker `PARTIALLY_FILLED` (`remaining=60`), keeps original FIFO priority.
- Taker partial fill + rest: `LIMIT BUY 100 @ 105` vs. resting `SELL 40 @ 100` → executes `40 @ 100`, rests `60 @ 105`.
- Multi-level sweep: sweeps 3 price levels, skips non-crossing 4th level, executes in strict best-price order.
- FIFO priority: 3 resting orders at same price (`seq=1,2,3`); incoming fill matches `seq=1`, then `seq=2`, leaving `seq=3` untouched.
- `MARKET` order full fill, partial fill with remainder canceled (`UNFILLED_REMAINDER`), and empty book (`CANCELED`, `NO_LIQUIDITY`).
- Cancel `NEW` order, cancel `PARTIALLY_FILLED` order (preserves `filledQty`), cancel already-`FILLED`/`CANCELED`/`REJECTED` (`409`).
- Rejections: halted instrument, unknown symbol, misaligned tick (`NOVA` tick=5), misaligned lot (`KITE` lot=10), out-of-band price, `MARKET` with priceTicks, `LIMIT` without priceTicks.

### 2.2 Property-Based Invariants (jqwik — log random seed!)
Generate sequences of 1–500 random commands (`LIMIT`, `MARKET`, `CANCEL`) across a tight price range (forces frequent crosses, sweeps, and partial fills). Assert after **every** command:
1. **No crossed book:** if both sides non-empty, `bestBidTicks < bestAskTicks`.
2. **Quantity conservation:** for every order, `originalQty == filledQty + remainingQty + canceledQty`.
3. **Trade balance:** `sum(buyFilledQty) == sum(sellFilledQty) == sum(trade.quantity)`.
4. **No zero/negative/empty levels** left in `TreeMap`.
5. **FIFO monotonicity:** within every price level, `acceptedEngineSeq` is strictly ascending.
6. **Replay determinism:** replaying the exact same command list into a fresh engine produces byte-for-byte identical trades, order states, and book snapshot.

### 2.3 Persistence, Constraints & Atomicity (Testcontainers)
- Flyway `V1` + `V2` apply cleanly from empty DB.
- Verify DB `CHECK` constraints reject negative prices, violated conservation sums, and `buy_order_id == sell_order_id`.
- Verify `UNIQUE (trader_id, client_order_id)` and `UNIQUE (instrument_id, engine_seq, fill_index)`.
- Verify full event-log replay from `order_events` equals open-order fast recovery state and live book snapshot.
- Verify cursor pagination returns every trade exactly once even while concurrent trades are inserted.

### 2.4 Concurrency & Race Conditions
- 16 concurrent threads submitting crossing orders across 2 instruments → zero deadlocks, zero crossed books, zero duplicate `engineSeq`, conservation holds across DB and in-memory snapshot.
- 8 concurrent threads submitting the **same** `(traderId, clientOrderId, identical payload)` → **exact 1** order created, exact 1 fill sequence executed, all others return `Idempotent-Replay: true` with identical `orderId`.
- Concurrent submit + same `(traderId, clientOrderId)` with **different** payload → exactly one wins, other gets `409 IDEMPOTENCY_PAYLOAD_MISMATCH`.
- Cancel-vs-fill race loop (1,000 iterations with `CyclicBarrier`) → never produces `filled + canceled != original` or negative `remainingQty`.
- Bounded queue saturation test → ingress rejects cleanly with `429 INGRESS_QUEUE_FULL` without dropping accepted commands or leaking memory.

### 2.5 Failure Injection & Crash Recovery
- Force exception during DB transaction commit → verify in-memory book rolls back cleanly (zero phantom resting orders, zero ghost trades, `lastEngineSeq` unchanged).
- Simulate ambiguous commit timeout (commit actually succeeds on PG, client sees timeout) → verify partition transitions to `RECOVERING`, rebuilds from PG, and subsequent retry with same `clientOrderId` returns original committed order (no duplicate execution).
- Restart Spring context against populated Testcontainers PostgreSQL → verify readiness stays `DOWN` until recovery finishes, then serves identical book snapshot.

## 3. Contract & Regression Rules

- Every API endpoint response is asserted against documented field names, numeric types, `errorCode`, and `X-Correlation-Id` echo.
- Every confirmed bug requires a regression test proven to **fail before the fix** and **pass after**.
- Zero `Thread.sleep` calls for synchronization — use `CountDownLatch`, `CyclicBarrier`, or bounded Awaitility polls where async HTTP responses are awaited.
