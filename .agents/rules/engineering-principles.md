# Engineering Principles

Detailed engineering standards complementing [AGENTS.md](../../AGENTS.md).

## 1. Design & Modularity

- Optimize for readability and changeability over cleverness.
- Enforce clear module boundaries: keep domain logic independent of web controllers, ORM entities, and transport DTOs.
- Model invariants explicitly in types and value objects (e.g., positive quantities, integer tick prices, legal state transitions) rather than relying on scattered `if` checks.
- Start with a **modular monolith** and strong internal boundaries. Introduce distributed components (message brokers, caches, microservices) only with a documented ADR showing measured bottlenecks or hard isolation requirements.
- Apply YAGNI to speculative abstractions, but never defer correctness, transaction safety, idempotency, or observability.

## 2. Correctness, Concurrency & Failure Handling

- Enumerate failure modes before writing code: invalid input, duplicate requests, concurrent updates, partial failures, dependency timeouts, process crashes, and clock skew.
- Define **state machines** for lifecycle-bearing entities (e.g., orders, imports, jobs) and enforce allowed transitions in a single place.
- Avoid floating-point (`float`/`double`) for money, prices, quantities, fees, or balances. Use integer minor units/ticks or `BigDecimal` with explicit scale and rounding mode.
- Prefer explicit ownership of mutable state (single-writer queues, confined actors, database row locks, or optimistic locking with version checks) over ad-hoc shared mutable collections.
- Never swallow exceptions. Translate errors at boundaries into typed, documented error contracts with stable codes and correlation IDs.

## 3. Observability & Operability

- Emit structured logs with correlation/request IDs and domain identifiers (order ID, instrument, client order ID) — never secrets or raw PII.
- Define key metrics alongside features: throughput, error/rejection counts, saturation, and latency percentiles (`p50`, `p95`, `p99`).
- Design configuration for fail-fast startup validation (reject invalid/missing required config before accepting traffic).
- Include health/readiness semantics that distinguish process liveness from dependency readiness.

## 4. Technology Defaults

- **Backend:** Java 21+, Spring Boot, Maven, PostgreSQL, Flyway (or Liquibase) for versioned migrations.
- **Frontend:** React, TypeScript (strict mode), Vite.
- **Scripts & CI:** POSIX shell (`sh` / `bash`) and GitHub Actions. **Do not** add Python as a project dependency.
- **Testing:** JUnit 5, AssertJ, Spring Boot test slices, Testcontainers (when Docker is available), jqwik for property-based tests where justified, JMH for dedicated JVM microbenchmarks.

## 5. Evidence & Verification

- Read compiler output, stack traces, query plans, and benchmark histograms directly. Never guess root causes from symptoms alone.
- Separate functional correctness tests from performance benchmarks; never make latency claims from debug runs or single iterations.
