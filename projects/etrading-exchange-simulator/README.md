# Electronic Trading Exchange Simulator

**Status:** Specification complete — awaiting approval before application implementation.

> [!IMPORTANT]
> **Educational Engineering Simulator Only.**
> This project uses **fictional instruments** (e.g., `ACME`, `NOVA`, `KITE`) and **synthetic market data**. It must **never** connect to real brokers, live exchanges, market-data vendors, real accounts, or production trading systems.

## Overview

A deterministic, single-node (modular monolith) simulated continuous limit order book exchange designed to explore core electronic-trading backend engineering challenges:

- Deterministic price-time priority (FIFO) matching.
- Single-writer per-instrument concurrency vs. concurrent-collection hazards.
- Exact integer tick/lot arithmetic (zero floating-point money/price bugs).
- Partial fills, market order exhaustion, cancellations, and rejection semantics.
- Request idempotency and duplicate-execution prevention.
- Durable append-only event history and crash recovery.
- Tail-latency observability (`p50`, `p95`, `p99`) and JMH benchmarking.

## Planned Technology Stack (v1)

| Layer | Choice | Notes |
| :--- | :--- | :--- |
| Backend | Java 21+, Spring Boot 3.x, Maven | Modular monolith (`domain`, `engine`, `persistence`, `api`, `observability`) |
| Persistence | PostgreSQL 16+, Flyway | Authoritative orders, executions, instruments, append-only event journal |
| Testing | JUnit 5, AssertJ, Spring Test, Testcontainers, jqwik | Correctness, invariants, concurrency, recovery |
| Benchmarks | JMH (separate Maven module/profile) | Isolated JVM matching-engine microbenchmarks |
| Frontend | React, TypeScript (strict), Vite | Order entry, book depth view, trade tape, latency metrics (Phase 2+) |
| Infrastructure | Docker Compose, GitHub Actions | Local PostgreSQL + CI checks |

**Explicitly deferred from v1:** Kafka, Redis, microservices, FIX protocol, clearing/settlement, real auth/SSO beyond simulated trader accounts (see [ADR-0004](./docs/adr/ADR-0004-defer-kafka-redis-microservices.md)).

## Documentation Map

| Document | Purpose |
| :--- | :--- |
| [AGENTS.md](./AGENTS.md) | Project-specific engineering guardrails & invariants |
| [docs/PRD.md](./docs/PRD.md) | Functional & non-functional requirements, milestones, non-goals |
| [docs/SYSTEM_DESIGN.md](./docs/SYSTEM_DESIGN.md) | Architecture, data flow, and deep dive on the 10 core challenges |
| [docs/DOMAIN_MODEL.md](./docs/DOMAIN_MODEL.md) | Entities, order state machine, invariants, PostgreSQL schema sketch |
| [docs/API_SPEC.md](./docs/API_SPEC.md) | REST endpoints, DTOs, idempotency, pagination, error contracts |
| [docs/TEST_STRATEGY.md](./docs/TEST_STRATEGY.md) | Unit, integration, contract, property, concurrency & crash tests |
| [docs/PERFORMANCE_PLAN.md](./docs/PERFORMANCE_PLAN.md) | Metrics, JMH benchmarks, load testing, `p50`/`p95`/`p99` rigor |
| [docs/SECURITY_THREAT_MODEL.md](./docs/SECURITY_THREAT_MODEL.md) | Threat model, educational guardrails, abuse & logging controls |
| [docs/adr/](./docs/adr/) | Architecture Decision Records (`ADR-0001` through `ADR-0005`) |

## Planned Local Development Workflow (Once Implemented)

No application source code exists yet. Once Milestone 1 implementation is approved, the project will support:

```sh
# 1. Start local PostgreSQL
docker compose up -d postgres

# 2. Build and run unit tests (no Docker required)
mvn test

# 3. Run full integration & persistence verification (requires Docker)
mvn verify

# 4. Run backend locally
mvn spring-boot:run -Dspring-boot.run.profiles=local

# 5. Run frontend locally (in frontend/)
npm ci && npm run dev
```
