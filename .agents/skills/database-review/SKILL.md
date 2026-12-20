---
name: database-review
description: >-
  Reviews relational database schemas, normalization, indexing, PostgreSQL query
  execution plans, locking, isolation levels, deadlocks, and backward-compatible
  migrations. Use when designing tables, tuning SQL queries, reviewing Flyway/Liquibase
  migrations, or diagnosing DB contention and deadlocks.
---

# Database Review

## Activation Criteria

- **Use when:** Designing PostgreSQL schemas, reviewing Flyway/Liquibase migrations, optimizing slow SQL queries, analyzing `EXPLAIN (ANALYZE, BUFFERS)` plans, debugging deadlocks/lock waits, or choosing isolation levels.
- **Do not use when:** Reviewing purely in-memory Java logic with no persistence interaction.

## Operating Procedure

1. **Review schema & normalization.**
   - Verify primary keys, foreign keys, `NOT NULL`, `CHECK` constraints, and `UNIQUE` constraints enforce invariants in the DB (not only in Java).
   - Check normalization (typically 3NF for OLTP); allow denormalization only with documented read-path evidence and update consistency plan.
   - Check data types: `BIGINT` ticks/minor units or `NUMERIC(p,s)` for financial values, `TIMESTAMPTZ` in UTC (never naive `TIMESTAMP`), explicit enums/check constraints, sensible `VARCHAR`/`TEXT` bounds.
2. **Audit index selection.**
   - Match B-tree column order to equality predicates first, then range/sort columns (leftmost prefix rule).
   - Consider partial indexes (e.g., active/open orders only), covering indexes (`INCLUDE`), and unique indexes for idempotency keys.
   - Check foreign key columns for missing indexes (prevents sequential scans on parent deletes/updates).
   - Flag redundant/over-indexing that slows write-heavy tables and inflates WAL/vacuum cost.
3. **Inspect query execution plans.**
   - Require `EXPLAIN (ANALYZE, BUFFERS)` on realistic data volume and cardinalities (warn when only toy data is used).
   - Spot `Seq Scan` on large tables, `Hash`/`Sort` spills to disk, row-estimate mispredictions (stale `ANALYZE`), non-sargable predicates (functions on indexed columns), and deep `OFFSET` pagination.
4. **Analyze locking, isolation & deadlocks.**
   - Verify PostgreSQL isolation level (`READ COMMITTED` default vs. `REPEATABLE READ` / `SERIALIZABLE` with retry loop for `40001` serialization failures).
   - Enforce deterministic lock acquisition order across multi-row updates (e.g., always lock by ascending `order_id` or `instrument_id`).
   - Evaluate `SELECT ... FOR UPDATE`, `FOR UPDATE SKIP LOCKED` (queue claims), optimistic locking (`version` column + `WHERE version = ?`), and advisory locks carefully.
   - Check long-running transactions that hold locks or block `VACUUM` / bloat tables.
5. **Review migration safety & backward compatibility.**
   - Apply **expand-and-contract** for zero-downtime changes: add nullable column → backfill in batches → dual-write/deploy code → add constraint (`NOT VALID` then `VALIDATE CONSTRAINT`) → remove old column in a later release.
   - Check PostgreSQL DDL lock severity: use `CREATE INDEX CONCURRENTLY` outside transactions where required; avoid adding `DEFAULT` with volatile expressions or rewriting large tables while serving traffic.
   - Verify migration rollback/forward-fix plan and checksum immutability (never edit an already-applied migration).
6. **Check operational concerns.** Verify retention/archival strategy for append-only event/execution logs, connection pool sizing, and backup/restore assumptions.

## Required Tools & Evidence

- DDL / migration SQL files, repository queries (SQL/JPQL), and entity mappings.
- `EXPLAIN (ANALYZE, BUFFERS)` output (or clearly state that query plans are theoretical until run against PostgreSQL).
- Estimated table sizes, read/write ratio, and growth rate.

## Expected Output Format

```markdown
## Database Review: <Schema / Query / Migration>

### 1. Schema & Invariant Assessment
### 2. Query Plan & Indexing Findings
| Severity | Table / Query | Observation | Recommended Fix | Trade-Off |
| :--- | :--- | :--- | :--- | :--- |

### 3. Locking, Isolation & Deadlock Analysis
### 4. Migration Safety & Rollback Plan
### 5. Verification Queries & Checks
```

## Verification Checklist

- [ ] Business invariants enforced with DB constraints (`NOT NULL`, `UNIQUE`, `CHECK`, FK).
- [ ] Financial values use `BIGINT` minor units/ticks or `NUMERIC(p,s)`; timestamps use `TIMESTAMPTZ` (UTC).
- [ ] Indexes align with actual `WHERE`, `JOIN`, and `ORDER BY` clauses without pointless duplicates.
- [ ] Multi-row lock order is deterministic; retry strategy defined for optimistic conflicts / `40001`.
- [ ] Migrations are backward compatible with the currently running app version and check lock duration.
- [ ] No already-applied migration files edited.
- [ ] Claims about plan performance distinguish measured `EXPLAIN` output from static analysis.

## Common Failure Modes

- **Non-sargable `WHERE` clauses:** Wrapping indexed columns in `LOWER(col)` or `DATE(created_at)` without a matching expression index.
- **Blocking DDL in production:** Running `CREATE INDEX` (non-concurrent) or `ALTER TABLE ... ADD CONSTRAINT` (full scan lock) on hot tables.
- **Ignoring write amplification:** Adding 10 indexes to an append-heavy trade/event table.
- **Missing retry on `SERIALIZABLE` / optimistic locking:** Treating transient conflicts as HTTP 500s.
- **Toy-data `EXPLAIN`:** Trusting a plan run on 50 rows where PostgreSQL picks `Seq Scan` regardless of indexes.
