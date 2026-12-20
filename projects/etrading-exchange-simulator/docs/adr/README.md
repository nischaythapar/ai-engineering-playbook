# Exchange Simulator ADRs

Architecture Decision Records for `etrading-exchange-simulator`.

| ADR | Title | Status |
| :--- | :--- | :--- |
| [ADR-0001](./ADR-0001-single-writer-per-instrument-matching.md) | Single-writer per-instrument matching architecture | Accepted |
| [ADR-0002](./ADR-0002-integer-tick-and-lot-arithmetic.md) | Integer tick and lot arithmetic (no floating point) | Accepted |
| [ADR-0003](./ADR-0003-event-persistence-and-crash-recovery.md) | Single-transaction PostgreSQL persistence and deterministic recovery | Accepted |
| [ADR-0004](./ADR-0004-defer-kafka-redis-microservices.md) | Defer Kafka, Redis, and microservices in v1 | Accepted |
| [ADR-0005](./ADR-0005-idempotency-and-duplicate-execution-prevention.md) | Request idempotency and duplicate-execution prevention | Accepted |
| [ADR-0006](./ADR-0006-amend-stp-and-event-boundaries.md) | Defer amend/replace, minimum STP, and separate OMS event schemas | Accepted (with modification) |
| [ADR-0007](./ADR-0007-basic-pre-trade-risk-and-submit-unknown.md) | Basic synchronous pre-trade risk gate and `SUBMIT_UNKNOWN` ambiguity policy | Accepted |
| [ADR-0012](./ADR-0012-multi-organisation-authorisation.md) | Multi-organisation authorisation (app-layer enforcement + RLS seam) | Accepted |
| [ADR-0013](./ADR-0013-durable-oms-execution-projection.md) | Durable OMS execution projection and idempotent allocation rollup | Accepted (with conditions) |
| [ADR-0014](./ADR-0014-legacy-identity-migration.md) | Legacy identity quarantine and explicit admin provisioning | Accepted |

*(v1 ADRs `ADR-0001`–`ADR-0005` reflect `MILESTONE-2-DESIGN-REVIEW.md`. Institutional ADRs `ADR-0006`, `ADR-0007`, and `ADR-0012`–`ADR-0014` reflect `INSTITUTIONAL_ARCHITECTURE_REVIEW.md` and human approval. `ADR-0008`–`ADR-0011` remain unallocated.)*
