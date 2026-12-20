# Messaging Experiments

Planned labs for exploring reliable asynchronous integration patterns *before* introducing brokers into production projects:

1. **Dual-write failure reproduction:** Show how writing PostgreSQL then publishing separately loses or duplicates events when a crash occurs between steps.
2. **Transactional outbox pattern:** Commit domain state + `outbox` row atomically, then drain with `SELECT ... FOR UPDATE SKIP LOCKED` and verify at-least-once recovery.
3. **Idempotent consumer deduplication:** Replay duplicate messages concurrently and prove exactly-once side effects via DB unique constraints.
4. **Poison-pill & retry backoff:** Bounded retries with exponential backoff + jitter + dead-letter queue semantics.

Use [experiment-template.md](../../docs/templates/experiment-template.md) when recording results.
