# ADR-0012: Multi-Organisation Authorisation (Application-Layer Enforcement + RLS Seam)

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Strict tenant isolation across `Northstar`, `Crestline`, `Apex`, and `Meridian Core Exchange`; fail-closed security; HikariCP safety; testable enforcement without premature dual-role DB complexity.

## Context

The existing simulator uses flat `trader_id` ownership checks in `ExchangeService` and flat `ADMIN` / `TRADER` / `VIEWER` roles in `SecurityConfig` (`V5`). Introducing competing buy-side organisations and a shared sell-side broker (`Apex`) requires airtight isolation on every private read, write, history, pagination, export, lifecycle-inspection, and admin endpoint.

## Decision

1. **Application-layer enforcement initially (no PostgreSQL RLS yet):**
   - Introduce an immutable **`OrderActorContext`** (`userId`, `orgId`, `orgType`, `deskId`, `role`, `traderId`, `entitlements`) derived **exclusively** from the authenticated PostgreSQL-backed session (`ExchangeUserPrincipal`). Request headers (`X-Trader-Id`, any future `X-Org-Id`) are never trusted.
   - Centralise all authorisation decisions in **`OrderAuthorizationPolicy`**, validating organisation ownership, desk entitlements, active `client_broker_relationships`, and strict non-trading `ADMIN` separation.
   - Require **mandatory organisation-scoped SQL predicates** on every institutional repository method (`WHERE owning_org_id = :orgId` or `broker_org_id = :orgId` as authorised). No institutional repository exposes an unscoped `findById(UUID)` to API or service callers.
   - **Fail closed** whenever organisation context is absent or incomplete (`403`/`404` without disclosing whether a foreign resource exists).
2. **Defense-in-depth verification:**
   - Extend `ArchitectureBoundaryTest` to detect unscoped institutional repository methods or controllers bypassing `OrderAuthorizationPolicy`.
   - Maintain a comprehensive cross-organisation negative integration test suite (`Northstar` vs `Crestline` vs `Apex` vs `ADMIN`, covering history, cursor pagination, lifecycle inspection, exports, and admin APIs).
3. **Future RLS seam:**
   - Introduce a `TenantTransactionExecutor` abstraction (pass-through in Phase 1) around institutional transactional work so PostgreSQL Row-Level Security (`SET LOCAL app.org_id`) can be added later via a separately approved ADR without rewriting repositories.
4. **Shared market data invariant:**
   - Shared L1/L2 book snapshots and trade tape DTOs must never include `org_id`, `desk_id`, `trader_id`, `broker_org_id`, or `parent_order_id`.

## Alternatives Considered

- **PostgreSQL RLS on Day 1:** Rejected for Phase 1 because HikariCP connection pooling requires strict `SET LOCAL` per transaction, dual DB roles (`migrator` vs non-`BYPASSRLS` app user), and separate system bypass contexts for startup recovery and background projection.

## Consequences

- **Positive:** Compile-time enforcement of tenant context, simple HikariCP operation, fast unit/Testcontainers testing, clean seam for future RLS.
- **Negative:** DB-level defense in depth awaits a future RLS ADR; mitigated by mandatory `ArchitectureBoundaryTest` guards and cross-org negative ITs.
