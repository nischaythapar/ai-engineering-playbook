# AGENTS.md — eTrading Exchange Simulator

Project-specific rules layered on top of the root [AGENTS.md](../../AGENTS.md). Follow both when working inside `projects/etrading-exchange-simulator/`.

## Hard Safety Guardrails

1. **Educational simulator only.** Never integrate with real brokers, live exchanges, real market-data feeds, or external trading credentials.
2. **Fictional data only.** Use only synthetic instruments (`ACME`, `NOVA`, `KITE`, etc.) and synthetic trader IDs (`trader-alpha`, `trader-beta`).

## Core Domain Invariants (Never Violate)

1. **No floating-point arithmetic.** Prices are `long priceTicks` (positive integer ticks scaled by instrument `tickSizeNanos` / decimal scale); quantities are `long quantity` (positive integer lots). Never use `float` or `double` anywhere in domain, engine, API JSON, or DB columns.
2. **Strict price-time priority (FIFO).** Better price matches first (highest bid, lowest ask); at the same price level, lower `exchangeSequence` matches first.
3. **No crossed book after processing a command.** After any order completes matching, `bestBidTicks < bestAskTicks` (whenever both sides are non-empty).
4. **Quantity conservation.** For every order: `originalQty == filledQty + remainingQty + canceledQty` (for terminal canceled orders) and `0 <= remainingQty <= originalQty`. Every trade matches exact equal quantities between one buy order and one sell order.
5. **Single-writer per instrument.** Do **not** mutate an instrument's order book from multiple threads concurrently or assume `ConcurrentHashMap`/`ConcurrentSkipListMap` guarantees atomic exchange semantics.
6. **Monotonic deterministic sequence numbers.** Matching assigns monotonically increasing per-instrument `engineSeq` values. Replaying the same command log produces the exact same trades, order states, and book depth.
7. **Idempotency & uniqueness.** `(traderId, clientOrderId)` is unique; every execution has a unique `(instrumentId, engineSeq, fillIndex)` / `tradeId`. Retries must never produce duplicate trades.
8. **No `ThreadLocal` / wall-clock timestamps inside matching logic.** Matching decisions depend strictly on command inputs and `engineSeq`; wall-clock UTC timestamps are metadata injected via `Clock`.

## Architectural Constraints (v1)

- Keep v1 as a **modular monolith** (Java 21+, Spring Boot, Maven, PostgreSQL, Flyway).
- Keep the matching engine core **pure Java** (zero Spring, zero JPA, zero HTTP annotations) so it is trivially unit-tested, property-tested, and benchmarked with JMH.
- Do **not** add Kafka, Redis, or microservices without an approved superseding ADR (see [ADR-0004](./docs/adr/ADR-0004-defer-kafka-redis-microservices.md)).
- Always read [docs/SYSTEM_DESIGN.md](./docs/SYSTEM_DESIGN.md) and [docs/DOMAIN_MODEL.md](./docs/DOMAIN_MODEL.md) before modifying matching, persistence, or recovery logic.
