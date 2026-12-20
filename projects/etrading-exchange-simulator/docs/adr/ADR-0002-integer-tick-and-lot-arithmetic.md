# ADR-0002: Integer Tick and Lot Arithmetic

- **Status:** Accepted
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

- **Positive:** Exact comparison/equality semantics, zero rounding bugs, minimal heap overhead, native `BIGINT` indexing in PostgreSQL, full signed 64-bit `long` range internally (never artificially constrained to JS safe integers in Java).
- **Negative:** Clients convert display decimals using `tickScale` (`BigDecimal` with `RoundingMode.UNNECESSARY` at API/UI boundaries). Guard arithmetic with `Math.addExact` / `Math.multiplyExact`. API JSON integers stay safe while instrument limits fit within `9_007_199_254_740_991`; future larger instruments require string serialization under `/v2`.
- **Verification:** Instrument tests covering `minPriceTicks % tickSizeTicks == 0`, `(priceTicks - minPriceTicks) % tickSizeTicks == 0`, `Math.addExact` overflow guards, and `ACME` (`tickScale=2, tickSize=1`), `NOVA` (`tickScale=2, tickSize=5`), `KITE` (`tickScale=3, lotSize=10`).
