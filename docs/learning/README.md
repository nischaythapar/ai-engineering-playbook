# Learning Roadmap & Notes

Focused study tracks aligned with backend, distributed systems, JVM, PostgreSQL, and electronic trading depth. Run `/learning-session` on real code or design docs in this repo, then capture distilled notes here.

## Priority Tracks

1. **JVM & Java 21+ Internals:** G1GC vs. ZGC pauses, allocation profiling with JFR/async-profiler, escape analysis, virtual thread pinning, memory visibility & happens-before (`JMM`).
2. **Concurrency & Exchange Systems:** Single-writer designs, bounded backpressure, price-time priority data structures, replay determinism, idempotency, coordinated omission in load tests.
3. **PostgreSQL Depth:** MVCC, vacuum/bloat, isolation levels (`READ COMMITTED` vs. `REPEATABLE READ` vs. `SERIALIZABLE`), lock queues, partial/covering indexes, `EXPLAIN (ANALYZE, BUFFERS)`.
4. **Spring Boot Internals:** Bean lifecycle, AOP proxies & `@Transactional` boundaries, HikariCP sizing, OSIV pitfalls, RFC 9457 error handling, Micrometer histogram tuning.
5. **Distributed Systems Fundamentals:** Dual-write problem, transactional outbox, at-least-once vs. idempotent processing, timeouts/retries/jitter, consensus intuition (why Raft/Paxos exists).

## Note Naming Convention

`YYYY-MM-DD-<topic>.md` containing: mental model, key trade-offs, failure modes, quiz questions I missed, and one follow-up experiment.
