# Database Performance Experiments

Planned PostgreSQL 16+ experiments (run once Docker/PostgreSQL is available locally):

1. **Composite & partial index selectivity:** Compare `EXPLAIN (ANALYZE, BUFFERS)` with 1M synthetic orders for active-order recovery (full index vs. partial `WHERE status IN ('NEW','PARTIALLY_FILLED')`).
2. **Keyset/cursor vs. `OFFSET` pagination:** Measure read latency at page 1, page 100, and page 10,000 on an append-heavy `executions` table.
3. **Isolation levels & lost updates:** Reproduce lost updates under `READ COMMITTED`, then eliminate them with atomic `UPDATE`, `SELECT ... FOR UPDATE`, optimistic `version`, and `SERIALIZABLE` + retry (`40001`).
4. **Index write amplification:** Benchmark bulk insert throughput with 1, 4, and 10 B-tree indexes on `executions` and inspect WAL volume.

Use [experiment-template.md](../../docs/templates/experiment-template.md) when recording results.
