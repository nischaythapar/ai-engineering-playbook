# Domain Model & Schema Specification

**Status:** Approved for Milestone 2 (v1.1 — incorporates independent design review resolutions)
**Precision rule:** Zero floating-point types. Prices are signed 64-bit integer `long` (`price_ticks` / `BIGINT`); quantities are signed 64-bit integer `long` (`quantity` / `BIGINT`). Overflow is guarded via `Math.addExact` / `Math.multiplyExact`. See [ADR-0002](./adr/ADR-0002-integer-tick-and-lot-arithmetic.md).

---

## 0. Package Ownership (`F-05`)

- **`com.nischay.exchange.domain` (pure JDK only):** Immutable value objects (`Symbol`, `OrderId`, `TradeId`, `PriceTicks`, `Quantity`), enums (`OrderSide`, `OrderType`, `TimeInForce`, `OrderStatus`, `InstrumentStatus`, `RejectReason`, `CancelReason`, `EventType`), `Instrument`, `Execution`, immutable snapshots (`BookLevelSnapshot`, `OrderBookSnapshot`), and `Order` (which owns its legal state-transition methods with **no public setters**).
- **`com.nischay.exchange.engine` (pure JDK + `domain` only):** Mutable single-writer structures (`PriceLevel`, `OrderBook`) and matching orchestration (`MatchingEngine`, commands/results, reversible deltas).

---

## 1. Core Value Objects & Enums

| Type | Representation | Constraints & Semantics |
| :--- | :--- | :--- |
| `Symbol` | `String` (uppercase ASCII) | Pattern `^[A-Z0-9]{1,12}$`, unique |
| `OrderId` | `UUID` | Deterministically derived via `UUID.nameUUIDFromBytes("exchange-sim:order:" + traderId.length() + ":" + traderId + ":" + clientOrderId)` (UTF-8; length-prefixed to prevent delimiter collisions) |
| `TradeId` | `UUID` | Deterministically derived via `UUID.nameUUIDFromBytes("exchange-sim:trade:" + instrumentId + ":" + engineSeq + ":" + fillIndex)` (UTF-8); unique across instruments, sequences, fills, and restarts (`F-04`) |
| `PriceTicks` | `long` (full signed 64-bit range internally) | `> 0`; against instrument: `minPriceTicks <= priceTicks <= maxPriceTicks` and `(priceTicks - minPriceTicks) % tickSizeTicks == 0`. `Instrument` enforces `minPriceTicks % tickSizeTicks == 0` so absolute and offset modulo checks always agree (`F-03`). |
| `Quantity` | `long` (full signed 64-bit range internally) | `> 0`; against instrument: `minQuantity <= quantity <= maxQuantity` and `quantity % lotSize == 0`. |
| `OrderSide` | enum | `BUY`, `SELL` |
| `OrderType` | enum | `LIMIT`, `MARKET` |
| `TimeInForce` | enum | `GTC` (Good-Til-Canceled — required for `LIMIT` in v1), `IOC` (Immediate-Or-Cancel — required for `MARKET` in v1) (`F-07`) |
| `OrderStatus` | enum (US spelling) | `NEW`, `PARTIALLY_FILLED`, `FILLED`, `CANCELED`, `REJECTED`. **No `OPEN` state:** `NEW` means accepted and resting on the book with `filledQty == 0`. Active/open orders are strictly `status IN ('NEW', 'PARTIALLY_FILLED')` (`F-02`). |
| `InstrumentStatus` | enum | `ACTIVE`, `HALTED` |
| `EngineSeq` | `long` | Strictly monotonic per instrument (`1, 2, 3, ...`). Assigned to every **persisted** per-instrument command, including persisted `REJECTED` orders on known instruments (`F-11`). |
| `EventType` | enum | `ORDER_ACCEPTED`, `ORDER_REJECTED`, `ORDER_PARTIALLY_FILLED`, `ORDER_FILLED`, `ORDER_CANCELED`, `TRADE_EXECUTED` |
| `RejectReason` | enum (pre-book validation failures on **known** instruments) | `INSTRUMENT_HALTED`, `INVALID_PRICE`, `PRICE_NOT_ALIGNED`, `PRICE_OUT_OF_BAND`, `INVALID_QUANTITY`, `QUANTITY_NOT_ALIGNED`, `MARKET_ORDER_PRICE_FORBIDDEN`, `LIMIT_ORDER_PRICE_REQUIRED`, `TIME_IN_FORCE_NOT_SUPPORTED` |
| `CancelReason` | enum (accepted orders transitioning to `CANCELED`) | `USER_REQUESTED`, `NO_LIQUIDITY` (`MARKET` with 0 fills), `UNFILLED_REMAINDER` (`MARKET` with `0 < filled < original`) (`F-07`) |

> **Decimal-to-Tick Boundary Conversion (`F-03`):** Internal Java domain and engine types operate strictly on full 64-bit `long` ticks/lots — **never** artificially capped to JavaScript's `Number.MAX_SAFE_INTEGER`. Any decimal↔tick conversion at API/UI boundaries uses `BigDecimal` with the instrument's `tickScale` and `RoundingMode.UNNECESSARY` (rejecting sub-tick fractional inputs).

> **Unknown Instrument Policy (`F-01`):** `UNKNOWN_INSTRUMENT` is **not** a persisted `Order` / `RejectReason` row because `orders.instrument_id` is a `NOT NULL REFERENCES instruments(instrument_id)` FK. Unknown symbols are rejected at the API/service layer with `404 INSTRUMENT_NOT_FOUND`, consume **no** `engineSeq`, and leave zero rows in `orders` or `order_events`.

> **Market Order Semantics (`F-07`):** Every `MARKET` order has `timeInForce = IOC` and `priceTicks = null`. It can **never** occupy `NEW` or `PARTIALLY_FILLED`:
> 1. **No liquidity:** Accepted → `CANCELED` (`filled=0, remaining=0, canceled=original, cancelReason=NO_LIQUIDITY`).
> 2. **Partial liquidity:** Matches available levels → remaining qty canceled → `CANCELED` (`0 < filled < original, remaining=0, canceled=original-filled, cancelReason=UNFILLED_REMAINDER`).
> 3. **Full liquidity:** Matches completely → `FILLED` (`filled=original, remaining=0, canceled=0`).

> **No In-Place Amend / Replace (`F-08`):** v1 has no order modification endpoint. Canceling and re-submitting creates a brand-new `orderId`, `clientOrderId`, and higher `acceptedEngineSeq`, always losing FIFO time priority.

---

## 2. Order Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> REJECTED : Failed domain validation\n(never enters book)
    [*] --> NEW : Accepted LIMIT (0 fills)\n(rests on book)
    [*] --> PARTIALLY_FILLED : Accepted LIMIT/MARKET\n(0 < filled < original)
    [*] --> FILLED : Accepted LIMIT/MARKET\n(filled == original)
    [*] --> CANCELED : Accepted MARKET\n(0 fills, no liquidity)

    NEW --> PARTIALLY_FILLED : Partial match (maker)
    NEW --> FILLED : Full match (maker)
    NEW --> CANCELED : Cancel request

    PARTIALLY_FILLED --> PARTIALLY_FILLED : Additional partial match
    PARTIALLY_FILLED --> FILLED : Final match fills remainder
    PARTIALLY_FILLED --> CANCELED : Cancel request (or MARKET\nunfilled remainder)

    FILLED --> [*]
    CANCELED --> [*]
    REJECTED --> [*]
```

**Terminal states:** `FILLED`, `CANCELED`, `REJECTED`. No transitions are legal out of any terminal state.

### Conservation Invariant (Checked in Java & PostgreSQL — `F-01`)

For every **accepted** order (`status != 'REJECTED'`):

```text
original_qty == filled_qty + remaining_qty + canceled_qty
```

- When `status == 'NEW'` (resting, zero fills): `filled_qty == 0`, `remaining_qty == original_qty`, `canceled_qty == 0`.
- When `status == 'PARTIALLY_FILLED'` (resting): `filled_qty > 0`, `remaining_qty > 0`, `canceled_qty == 0`, `filled_qty + remaining_qty == original_qty`.
- When `status == 'FILLED'`: `filled_qty == original_qty`, `remaining_qty == 0`, `canceled_qty == 0`.
- When `status == 'CANCELED'`: `remaining_qty == 0`, `canceled_qty > 0`, `filled_qty + canceled_qty == original_qty`.
- When `status == 'REJECTED'` (**excluded** from conservation sum because it never enters the book): `filled_qty == 0`, `remaining_qty == 0`, `canceled_qty == 0`.

**Cross-order invariant:** Across all orders and executions for an instrument, `sum(buy.filledQty) == sum(sell.filledQty) == sum(execution.quantity)`.

### Sequence & FIFO Immutability Rules (`F-09`, `F-11`)

- **`acceptedEngineSeq` is immutable** once an order enters the book. Partial fills update `filledQty`, `remainingQty`, `status`, and `lastEngineSeq` — **never** `acceptedEngineSeq` (nor in the persistence `UPDATE ... SET` clause).
- **Wall-clock timestamps never break ties.** Equal `Instant` values are ordered strictly by ascending `acceptedEngineSeq`.
- **Persisted rejections on known instruments** consume a monotonic per-instrument `engineSeq` (keeping `orders.last_engine_seq NOT NULL CHECK (last_engine_seq > 0)` intact). Market-data/book consumers understand that `engineSeq` gaps between trades represent cancels or persisted rejections.

### Event Payload Schema Versioning (`F-12`)

Every `order_events.payload_json` document must include `"schemaVersion": 1` so future replay/migration tooling can evolve payload shapes safely.

### Self-Trade Note (`F-13`)

Self-matching is allowed in v1 when the same `trader_id` holds two distinct orders (`buy_order_id <> sell_order_id`). `executions` intentionally omits `buyer_trader_id` / `seller_trader_id` / `is_self_trade` columns in v1 to keep the table lean; analytics queries can join `orders` on `buy_order_id` and `sell_order_id`.

---

## 3. PostgreSQL Schema Sketch (`V1__initial_schema.sql`)

```sql
CREATE TABLE instruments (
    instrument_id      BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    symbol             VARCHAR(12)  NOT NULL UNIQUE,
    name               VARCHAR(100) NOT NULL,
    tick_scale         SMALLINT     NOT NULL CHECK (tick_scale BETWEEN 0 AND 8),
    tick_size_ticks    BIGINT       NOT NULL CHECK (tick_size_ticks > 0),
    lot_size           BIGINT       NOT NULL CHECK (lot_size > 0),
    min_price_ticks    BIGINT       NOT NULL CHECK (min_price_ticks > 0),
    max_price_ticks    BIGINT       NOT NULL CHECK (max_price_ticks >= min_price_ticks),
    min_quantity       BIGINT       NOT NULL CHECK (min_quantity > 0),
    max_quantity       BIGINT       NOT NULL CHECK (max_quantity >= min_quantity),
    status             VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE', 'HALTED')),
    last_engine_seq    BIGINT       NOT NULL DEFAULT 0 CHECK (last_engine_seq >= 0),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE orders (
    order_id           UUID         PRIMARY KEY,
    instrument_id      BIGINT       NOT NULL REFERENCES instruments (instrument_id),
    trader_id          VARCHAR(64)  NOT NULL,
    client_order_id    VARCHAR(64)  NOT NULL,
    request_hash       CHAR(64)     NOT NULL, -- SHA-256 hex of canonical request payload
    side               VARCHAR(4)   NOT NULL CHECK (side IN ('BUY', 'SELL')),
    order_type         VARCHAR(6)   NOT NULL CHECK (order_type IN ('LIMIT', 'MARKET')),
    price_ticks        BIGINT       NULL,
    original_qty       BIGINT       NOT NULL CHECK (original_qty > 0),
    filled_qty         BIGINT       NOT NULL DEFAULT 0 CHECK (filled_qty >= 0),
    remaining_qty      BIGINT       NOT NULL CHECK (remaining_qty >= 0),
    canceled_qty       BIGINT       NOT NULL DEFAULT 0 CHECK (canceled_qty >= 0),
    status             VARCHAR(16)  NOT NULL CHECK (
                           status IN ('NEW', 'PARTIALLY_FILLED', 'FILLED', 'CANCELED', 'REJECTED')
                       ),
    reason_code        VARCHAR(40)  NULL,
    accepted_engine_seq BIGINT      NULL,
    last_engine_seq    BIGINT       NOT NULL CHECK (last_engine_seq > 0),
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,

    CONSTRAINT uq_orders_trader_client_id UNIQUE (trader_id, client_order_id),
    CONSTRAINT ck_orders_price_by_type CHECK (
        (order_type = 'LIMIT'  AND price_ticks IS NOT NULL AND price_ticks > 0) OR
        (order_type = 'MARKET' AND price_ticks IS NULL)
    ),
    CONSTRAINT ck_orders_qty_conservation CHECK (
        (status = 'REJECTED' AND filled_qty = 0 AND remaining_qty = 0 AND canceled_qty = 0) OR
        (status = 'NEW' AND filled_qty = 0 AND remaining_qty = original_qty AND canceled_qty = 0) OR
        (status = 'PARTIALLY_FILLED' AND filled_qty > 0 AND remaining_qty > 0 AND canceled_qty = 0 AND filled_qty + remaining_qty = original_qty) OR
        (status = 'FILLED' AND filled_qty = original_qty AND remaining_qty = 0 AND canceled_qty = 0) OR
        (status = 'CANCELED' AND remaining_qty = 0 AND canceled_qty > 0 AND filled_qty + canceled_qty = original_qty)
    )
);

-- Fast startup recovery of active resting orders in strict FIFO order
CREATE INDEX idx_orders_open_recovery
    ON orders (instrument_id, accepted_engine_seq)
    WHERE status IN ('NEW', 'PARTIALLY_FILLED');

-- Trader order lookup
CREATE INDEX idx_orders_trader_created
    ON orders (trader_id, created_at DESC);

CREATE TABLE executions (
    trade_id           UUID         PRIMARY KEY,
    instrument_id      BIGINT       NOT NULL REFERENCES instruments (instrument_id),
    engine_seq         BIGINT       NOT NULL CHECK (engine_seq > 0),
    fill_index         INT          NOT NULL CHECK (fill_index >= 0),
    buy_order_id       UUID         NOT NULL REFERENCES orders (order_id),
    sell_order_id      UUID         NOT NULL REFERENCES orders (order_id),
    taker_order_id     UUID         NOT NULL REFERENCES orders (order_id),
    maker_order_id     UUID         NOT NULL REFERENCES orders (order_id),
    aggressor_side     VARCHAR(4)   NOT NULL CHECK (aggressor_side IN ('BUY', 'SELL')),
    price_ticks        BIGINT       NOT NULL CHECK (price_ticks > 0),
    quantity           BIGINT       NOT NULL CHECK (quantity > 0),
    executed_at        TIMESTAMPTZ  NOT NULL,

    CONSTRAINT uq_executions_seq_fill UNIQUE (instrument_id, engine_seq, fill_index),
    CONSTRAINT ck_executions_distinct_orders CHECK (buy_order_id <> sell_order_id)
);

-- Cursor pagination for public trade tape
CREATE INDEX idx_executions_instrument_seq
    ON executions (instrument_id, engine_seq DESC, fill_index DESC);

-- Append-only event journal (audit trail + full replay verification)
CREATE TABLE order_events (
    event_id           BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    instrument_id      BIGINT       NOT NULL REFERENCES instruments (instrument_id),
    order_id           UUID         NOT NULL REFERENCES orders (order_id),
    engine_seq         BIGINT       NOT NULL CHECK (engine_seq > 0),
    event_index        INT          NOT NULL CHECK (event_index >= 0),
    event_type         VARCHAR(28)  NOT NULL CHECK (
                           event_type IN (
                               'ORDER_ACCEPTED', 'ORDER_REJECTED',
                               'ORDER_PARTIALLY_FILLED', 'ORDER_FILLED',
                               'ORDER_CANCELED', 'TRADE_EXECUTED'
                           )
                       ),
    payload_json       JSONB        NOT NULL,
    correlation_id     VARCHAR(64)  NULL,
    occurred_at        TIMESTAMPTZ  NOT NULL,

    CONSTRAINT uq_order_events_seq_idx UNIQUE (instrument_id, engine_seq, event_index)
);

CREATE INDEX idx_order_events_order_seq
    ON order_events (order_id, engine_seq ASC, event_index ASC);
```

### Seed Instruments (`V2__seed_fictional_instruments.sql`)

| Symbol | Name (Fictional) | `tick_scale` | `tick_size_ticks` | `lot_size` | `min_price_ticks` | `max_price_ticks` | `max_quantity` |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `ACME` | Acme Robotics Sim Corp | 2 | 1 | 1 | 100 (`1.00`) | 1000000 (`10000.00`) | 100000 |
| `NOVA` | Nova Grid Energy Sim | 2 | 5 | 1 | 500 (`5.00`) | 500000 (`5000.00`) | 100000 |
| `KITE` | Kite Transit Sim Ltd | 3 | 1 | 10 | 1000 (`1.000`) | 5000000 (`5000.000`) | 1000000 |

*(Note: `ACME` allows `$0.01` increments, `NOVA` exercises non-unit tick size `0.05`, and `KITE` exercises 3-decimal ticks and lot size `10`.)*

## 4. Matching Algorithm Contract (Pseudocode)

```text
match(command):
  assign engineSeq = lastEngineSeq + 1
  validate against instrument (status, price band, tick/lot alignment)
  if invalid:
    emit ORDER_REJECTED
    return rejected order (does not enter book)

  remaining = command.quantity
  fills = []

  while remaining > 0 and opposingBook.isNotEmpty():
    bestLevel = opposingBook.bestLevel()
    if command.type == LIMIT and not crosses(command.side, command.priceTicks, bestLevel.priceTicks):
      break

    maker = bestLevel.peekOldest()  // FIFO head
    fillQty = min(remaining, maker.remainingQty)
    execPrice = maker.priceTicks    // Always maker price

    record fill (execPrice, fillQty, maker, taker, engineSeq, fillIndex++)
    maker.remainingQty -= fillQty
    maker.filledQty += fillQty
    remaining -= fillQty

    if maker.remainingQty == 0:
      maker.status = FILLED
      bestLevel.popOldest()
      remove maker from orderIndex
      if bestLevel.isEmpty(): opposingBook.removeLevel(bestLevel.priceTicks)
    else:
      maker.status = PARTIALLY_FILLED

  if command.type == LIMIT and remaining > 0:
    rest taker on ownBook[command.priceTicks] tail with acceptedEngineSeq = engineSeq
    taker.status = (fills.isEmpty() ? NEW : PARTIALLY_FILLED)
  else if command.type == MARKET and remaining > 0:
    taker.canceledQty = remaining
    taker.remainingQty = 0
    taker.status = CANCELED  // reason = NO_LIQUIDITY if filled == 0 else UNFILLED_REMAINDER
  else:
    taker.status = FILLED
```

## 5. Key Domain Edge Cases

- **Price band crossing:** `LIMIT` buy at `105` against resting ask at `100` fills at `100` (price improvement for buyer).
- **Multi-level sweep:** `LIMIT` buy qty `100` at `105` matches ask `40 @ 100`, then `35 @ 102`, then rests `25 @ 105`.
- **FIFO tie-breaking:** Two resting asks at `100` with `engineSeq` `10` and `11` — order `10` fills completely before order `11` receives any fill.
- **Cancel on partial fill:** Resting order qty `50` fills `20` → cancel removes remaining `30`, ends `CANCELED` with `filled=20, remaining=0, canceled=30`.
