# ADR-0002: Integer Tick and Lot Arithmetic

- **Status:** Proposed
- **Date:** 2026-12-20
- **Decision Drivers:** Exact financial arithmetic, deterministic comparisons, low GC allocation, PostgreSQL portability.

## Context

Representing prices or quantities as IEEE-754 floating-point (`float`/`double`) causes representation bugs (`0.1 + 0.2 != 0.3`), subtle map-key mismatches in `TreeMap<Double, ...>`, and rounding drift.

## Decision

Represent all prices as exact integer **`long priceTicks`** and all quantities as exact integer **`long quantity`** (lots), interpreted using each instrument's `tickScale` (decimal places), `tickSizeTicks`, and `lotSize`. Database columns use `BIGINT`. API payloads use integer fields (`priceTicks`, `quantity`) plus `tickScale` on instrument/book responses.

## Alternatives Considered

| Option | Pros | Cons / Why Rejected for v1 |
| :--- | :--- | :--- |
| **`float` / `double`** | Fast CPU ops | **Disqualified** — binary rounding errors corrupt price-level keys, spreads, and conservation invariants. |
| **`BigDecimal` everywhere** | Arbitrary decimal precision | Higher allocation/GC overhead on matching hot paths, `equals()` vs `compareTo()` scale pitfalls (`10.0` vs `10.00`), slower `TreeMap` lookups. Keep `BigDecimal` only for display formatting or future fee/notional calculations if needed. |

## Consequences

- **Positive:** Exact comparison/equality semantics, zero rounding bugs, minimal heap overhead, native `BIGINT` indexing in PostgreSQL.
- **Negative:** Clients must convert display decimals using `tickScale` (e.g., `10050` with `tickScale=2` → `100.50`). Must guard against `long` overflow when computing notional (`Math.multiplyExact` or `BigInteger`/`BigDecimal` if notional is ever computed).
- **Verification:** Instrument tests covering `tickScale=2, tickSize=1` (`ACME`), `tickScale=2, tickSize=5` (`NOVA`), and `tickScale=3, lotSize=10` (`KITE`).
