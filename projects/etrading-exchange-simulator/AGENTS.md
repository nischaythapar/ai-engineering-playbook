# AGENTS.md — eTrading Exchange Simulator

Project-specific rules layered on top of the root [AGENTS.md](../../AGENTS.md). Follow both when working inside `projects/etrading-exchange-simulator/`.

## Hard Safety Guardrails

1. **Educational simulator only.** Never integrate with real brokers, live exchanges, real market-data feeds, or external trading credentials.
2. **Fictional data only.** Use only synthetic instruments (`ACME`, `NOVA`, `KITE`, etc.) and synthetic trader IDs (`trader-alpha`, `trader-beta`).

## Core Domain Invariants (Never Violate)

1. **No floating-point arithmetic.** Prices are `long priceTicks` (positive integer ticks scaled by instrument `tickSizeNanos` / decimal scale); quantities are `long quantity` (positive integer lots). Never use `float` or `double` anywhere in domain, engine, API JSON, or DB columns.
2. **Strict price-time priority (FIFO).** Better price matches first (highest bid, lowest ask); at the same price level, lower `exchangeSequence` matches first.
3. **No crossed book after processing a command.** After any order completes matching, `bestBidTicks < bestAskTicks` (whenever both sides are non-empty).
4. **Quantity conservation (accepted orders).** For every **accepted** order (`status != 'REJECTED'`): `originalQty == filledQty + remainingQty + canceledQty` and `0 <= remainingQty <= originalQty`. `REJECTED` orders never enter the book and enforce `filledQty == 0`, `remainingQty == 0`, `canceledQty == 0`. Every trade matches exact equal quantities between one buy order and one sell order.
5. **Single-writer per instrument.** Do **not** mutate an instrument's order book from multiple threads concurrently or assume `ConcurrentHashMap`/`ConcurrentSkipListMap` guarantees atomic exchange semantics.
6. **Monotonic deterministic sequence numbers & IDs.** Every persisted per-instrument command (including persisted rejections on known instruments) assigns a strictly monotonic per-instrument `engineSeq`. `acceptedEngineSeq` is immutable after acceptance (never updated on partial fills). `tradeId` is derived deterministically from `(instrumentId, engineSeq, fillIndex)` and `orderId` from `(traderId, clientOrderId)` so replay is bit-identical across restarts.
7. **Idempotency & uniqueness.** `(traderId, clientOrderId)` is unique; every execution has a unique `(instrumentId, engineSeq, fillIndex)` and deterministic `tradeId`. Retries must never produce duplicate trades.
8. **No `ThreadLocal` / wall-clock timestamps inside matching logic.** Matching decisions depend strictly on command inputs and `engineSeq`; wall-clock UTC timestamps are metadata injected via `Clock`.
9. **Package ownership (`domain` vs `engine`).** Immutable value objects, enums, snapshots, and `Order` state-transition rules live in `domain` (JDK only). Mutable single-writer book structures (`PriceLevel`, `OrderBook`, `MatchingEngine`) live in `engine` (JDK + `domain` only).

## Architectural Constraints (v1)

- Keep v1 as a **modular monolith** (Java 21+, Spring Boot, Maven, PostgreSQL, Flyway).
- Keep the matching engine core **pure Java** (zero Spring, zero JPA, zero HTTP annotations) so it is trivially unit-tested, property-tested, and benchmarked with JMH.
- Do **not** add Kafka, Redis, or microservices without an approved superseding ADR (see [ADR-0004](./docs/adr/ADR-0004-defer-kafka-redis-microservices.md)).
- Always read [docs/SYSTEM_DESIGN.md](./docs/SYSTEM_DESIGN.md) and [docs/DOMAIN_MODEL.md](./docs/DOMAIN_MODEL.md) before modifying matching, persistence, or recovery logic.

## Repeatable Feature-Delivery Workflow

Use [docs/PRODUCT_BACKLOG.md](./docs/PRODUCT_BACKLOG.md) as the canonical backlog (synchronized with `docs/PRODUCT_BACKLOG.xlsx`). Work strictly one story at a time:

1. Select a `READY` story (all dependencies `DONE`, acceptance criteria unambiguous).
2. Read the story's acceptance criteria, dependencies, and referenced specs/ADRs.
3. Review relevant architecture and design documents (`SYSTEM_DESIGN.md`, `DOMAIN_MODEL.md`, `API_SPEC.md`, `TEST_STRATEGY.md`).
4. Create a concise written implementation plan before editing code.
5. Implement **only** the approved story and necessary supporting changes — never silently expand scope.
6. Write and execute the mapped automated tests.
7. Verify every acceptance criterion against actual command output.
8. Perform an independent code review (`code-review` skill / `independent-reviewer` role brief).
9. Update the story status and record exact test evidence in both `docs/PRODUCT_BACKLOG.md` and `docs/PRODUCT_BACKLOG.xlsx`.
10. Update relevant documentation/ADRs if clarifications occurred.
11. Move to the next `READY` story only after the current story is accepted.

**Hard Status Rules:**
- **Never** mark a story `DONE` solely because code was generated — a story becomes `DONE` only after every acceptance criterion is verified and required tests pass with executed output.
- **Never** silently expand scope — log newly discovered work as a new backlog story.
- Record any specification gap or requirement change in the Decision and Change Log before coding around it.
