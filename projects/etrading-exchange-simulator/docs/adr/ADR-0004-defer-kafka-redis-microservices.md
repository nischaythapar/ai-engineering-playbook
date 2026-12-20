# ADR-0004: Defer Kafka, Redis, and Microservices in v1

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Simplicity, learning focus on core trading correctness, low local operational overhead.

## Context

Electronic trading platforms often operate multi-service topologies with Kafka/Aeron, Redis, and dedicated market-data gateways. Introducing those components before core matching semantics, idempotency, persistence, and benchmarking exist adds failure modes (broker outages, rebalancing, serialization drift, cache staleness) without solving any v1 problem.

## Decision

Implement v1 as a **single Spring Boot modular monolith backed by PostgreSQL**, with clean internal package boundaries (`domain`, `engine`, `persistence`, `service`, `api`, `observability`). Do **not** include Kafka, Redis, or separate deployable microservices in v1.

## Revisit Triggers (When to Write a Superseding ADR)

- **Kafka (via transactional outbox):** When multiple independent downstream consumers (surveillance, analytics, notifications, historical replay pipeline) must subscribe durably without coupling to the matching engine.
- **Redis:** When read-path load spans multiple application replicas and cannot be served cleanly by per-node immutable snapshots or PostgreSQL read replicas.
- **Microservice split:** When independent scaling, fault isolation, or release cadences are measurably blocked by the modular monolith.

## Consequences

- **Positive:** Entire system boots with one `docker compose up -d postgres` and one `mvn spring-boot:run`; debugging uses one stack trace and one ACID transaction; focus stays on matching correctness and tail latency.
- **Negative:** Single process limits horizontal write scaling and high availability (acceptable for an educational simulator).
- **Verification:** Dependency review of `pom.xml` confirms zero Kafka/Redis dependencies in v1.
