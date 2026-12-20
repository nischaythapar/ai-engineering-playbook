# Engineering Experiments

Controlled, hypothesis-driven labs for building intuition through measurement rather than guesswork. Copy [experiment-template.md](../docs/templates/experiment-template.md) for every experiment run.

| Area | Directory | Focus |
| :--- | :--- | :--- |
| Concurrency | [concurrency/](./concurrency/README.md) | Single-writer vs. locks vs. concurrent maps; virtual thread pinning |
| Messaging | [messaging/](./messaging/README.md) | Transactional outbox, duplicate delivery, idempotent consumers |
| Database Performance | [database-performance/](./database-performance/README.md) | Indexing, `EXPLAIN (ANALYZE, BUFFERS)`, cursor vs. offset, locking |
| AI Agent Evaluations | [ai-agent-evaluations/](./ai-agent-evaluations/README.md) | Benchmarking skills/prompts on known buggy Java/SQL diffs |

**Rule:** Use Java, TypeScript, SQL, or shell scripts — no Python dependencies. Record environment specs and exact repro commands alongside every result.
