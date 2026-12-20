---
name: architecture-review
description: >-
  Conducts a rigorous software architecture review covering requirements, component
  boundaries, coupling, scalability, fault tolerance, data consistency, transactions,
  security, operational complexity, and trade-offs. Use when evaluating a system
  design, RFC, major feature proposal, refactor, or ADR.
---

# Architecture Review

## Activation Criteria

- **Use when:** Reviewing a proposed system design, RFC, ADR, new service/module boundary, major refactor, or scaling/reliability concern.
- **Do not use when:** Performing a line-by-line code review (`code-review`), tuning a single slow query (`database-review`), or optimizing a hot method (`performance-engineering`).

## Operating Procedure

1. **Frame requirements & assumptions.** Extract functional requirements, non-functional targets (throughput, `p50`/`p95`/`p99` latency, durability, availability, consistency), explicit constraints, and unstated assumptions.
2. **Map component boundaries & data flow.** Trace requests, commands, events, and persistent state across components. Identify synchronous vs. asynchronous hops and trust boundaries.
3. **Evaluate coupling & cohesion.** Check whether domain rules leak into controllers, persistence entities, or transport DTOs. Flag cyclic dependencies, god modules, and premature microservices.
4. **Analyze data consistency & transaction boundaries.** Verify which invariants require strict ACID transactions, optimistic/pessimistic locking, single-writer serialization, or eventual consistency with idempotent reconciliation.
5. **Assess scalability & bottlenecks.** Locate single points of contention (locks, DB hot rows, connection pools, queues, GC pressure, fan-out amplification) and model growth curves.
6. **Assess fault tolerance & recovery.** Trace what happens on timeout, duplicate delivery, partial write, crash mid-operation, restart replay, and downstream outage.
7. **Evaluate security & operational complexity.** Check authn/authz boundaries, secret handling, auditability, observability (metrics/logs/traces), migration complexity, rollback safety, and on-call burden.
8. **Compare alternatives & trade-offs.** Contrast at least two viable options (including the simplest viable baseline) against actual requirements, noting why rejected options lose.
9. **Produce prioritized findings & ADR decision points.** Rank findings (`Blocker`, `High`, `Medium`, `Low`) and list decisions requiring formal ADRs.

## Required Tools & Evidence

- Design docs, PRDs, ADRs, schema/API specs, and existing source tree / dependency layout.
- Quantitative assumptions (expected QPS, payload sizes, retention, SLOs) — explicitly mark estimates as assumptions.
- Verified library/database guarantees (never invent isolation or delivery semantics).

## Expected Output Format

```markdown
## Architecture Review: <System / Proposal>

### 1. Requirements, Constraints & Key Assumptions
- Confirmed requirements: ...
- Unstated/unverified assumptions: ...

### 2. Boundary & Consistency Summary
- Architecture overview / data flow (ASCII or Mermaid if helpful)
- Source of truth per entity & transaction boundary

### 3. Findings (Prioritized)
| Severity | Category | Finding & Impact | Concrete Recommendation |
| :--- | :--- | :--- | :--- |

### 4. Alternatives & Trade-Offs
| Option | Strengths | Costs / Risks | Verdict |
| :--- | :--- | :--- | :--- |

### 5. Operational & Security Notes
- Failure/recovery gaps, observability needs, security boundary concerns

### 6. Decisions Requiring ADRs / Open Questions
```

## Verification Checklist

- [ ] Functional and non-functional requirements separated from assumptions.
- [ ] Every mutable domain entity has one explicit owner and consistency model.
- [ ] Transaction boundaries align with business invariants (no hidden dual-writes).
- [ ] Crash, retry, duplicate-request, and partial-failure paths traced.
- [ ] Security boundaries, observability signals, and rollback path reviewed.
- [ ] Simplest viable alternative evaluated honestly before recommending new infrastructure.
- [ ] High-impact trade-offs flagged for ADRs.

## Common Failure Modes

- **Resume-driven architecture:** Recommending Kafka, Redis, or microservices without measured bottlenecks or ADR justification.
- **Ignoring the dual-write problem:** Updating DB and emitting events/publishing messages separately without an outbox/WAL/recovery plan.
- **Hand-waving "thread-safe":** Assuming concurrent collections guarantee multi-step business invariants or deterministic ordering.
- **Missing operational cost:** Approving a design with no metrics, backup/recovery procedure, or migration rollback strategy.
