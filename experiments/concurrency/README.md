# Concurrency Experiments

Planned Java 21+ / JMH / JUnit 5 labs to validate intuition behind the exchange simulator:

1. **Single-writer queue vs. `ReentrantLock` vs. flawed `ConcurrentSkipListMap`:** Measure correctness defects (crossed books, lost updates, non-deterministic seq) and `p50`/`p95`/`p99` latency under contention.
2. **Virtual thread pinning demo:** Compare `synchronized` vs. `ReentrantLock` around blocking I/O under Java 21 with `-Djdk.tracePinnedThreads=full`.
3. **Bounded backpressure queues:** Compare `ArrayBlockingQueue` rejection vs. `LinkedBlockingQueue` unbounded memory growth under producer spikes.
4. **False sharing & allocation:** Measure cache-line contention / boxing overhead in hot counters (`long` vs. `LongAdder` vs. padded fields).

Use [experiment-template.md](../../docs/templates/experiment-template.md) when recording results.
