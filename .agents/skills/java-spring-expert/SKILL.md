---
name: java-spring-expert
description: >-
  Guides design, implementation, and review of Java 21+ and Spring Boot backend
  systems covering JVM internals, garbage collection, concurrency, DI and bean
  lifecycle, transactions, JPA/Hibernate, REST APIs, exception handling, and profiling.
  Use when writing, refactoring, troubleshooting, or reviewing Java/Spring code.
---

# Java & Spring Boot Expert

## Activation Criteria

- **Use when:** Designing, implementing, refactoring, debugging, or reviewing Java 21+ / Spring Boot code, Maven builds, Spring beans/transactions, JPA/Hibernate mappings, JVM tuning, or REST controllers.
- **Do not use when:** Reviewing purely frontend TypeScript/React code or standalone SQL migrations without JVM/ORM context (`database-review`).

## Operating Procedure

1. **Inspect project baseline.** Check Java version (`pom.xml`), Spring Boot version, dependencies, profiles, thread model (platform vs. virtual threads), GC settings, and test setup.
2. **Verify Java 21+ & domain modeling.** Prefer records for immutable DTOs/value objects, sealed interfaces for closed state/result hierarchies, pattern matching where clearer, and integer ticks/minor units or `BigDecimal` (explicit scale/rounding) for financial values.
3. **Check JVM internals & GC impact.** Look for excessive short-lived allocations on hot paths, boxing/unboxing of primitives (`Long`/`BigDecimal` churn), retained references in static/cache maps, unbounded queues, `ThreadLocal` leaks, and inappropriate GC collector assumptions (G1GC vs. ZGC trade-offs).
4. **Check threading & concurrency.**
   - Avoid pinning virtual threads (`synchronized` blocks around blocking I/O or native calls).
   - Verify visibility (`volatile`, `final`, immutability), atomicity (compound check-then-act requires lock/CAS/single-writer), and lock ordering.
   - Ensure executors have bounded queues, explicit rejection policies, meaningful thread names, and graceful shutdown.
   - Never rely on `ConcurrentHashMap` alone for multi-key invariants.
5. **Audit Spring DI & bean lifecycle.**
   - Use constructor injection with `final` fields; avoid field injection and circular dependencies.
   - Treat singleton beans as stateless or explicitly synchronized.
   - Account for proxy-based AOP boundaries: `@Transactional`, `@Async`, `@Cacheable`, and `@Retryable` do **not** trigger on self-invocation within the same class.
   - Verify `@PostConstruct` / `SmartLifecycle` ordering and clean shutdown (`DisposableBean` / `@PreDestroy`).
6. **Verify transaction management.**
   - Keep transactions short; **never** hold DB transactions open across remote HTTP calls, message publishes, or user waits.
   - Check propagation (`REQUIRED` vs. `REQUIRES_NEW`), isolation, `readOnly = true` for read paths, and rollback rules (Spring rolls back only unchecked exceptions by default unless `rollbackFor` is specified).
7. **Audit JPA & Hibernate behavior.**
   - Watch for N+1 queries, accidental `EAGER` fetching, cartesian products, missing pagination on queries, dirty-checking overhead on bulk reads, `equals`/`hashCode` bugs on mutable entity IDs, and `spring.jpa.open-in-view` leaking DB connections into web rendering (disable OSIV by default).
   - Prefer explicit fetch joins / projections / jOOQ or JDBC when SQL control or throughput matters.
8. **Verify REST & exception handling.**
   - Separate request/response DTOs from JPA entities.
   - Validate inputs with Bean Validation (`@Valid`, explicit constraints).
   - Centralize error mapping via `@RestControllerAdvice` producing stable error contracts (e.g., RFC 9457 `ProblemDetail`) without leaking stack traces or SQL internals.
9. **Profile before tuning.** Use JFR (Java Flight Recorder), `jcmd`, async-profiler, or JMH benchmarks (separate from unit tests) before altering GC flags, pool sizes, or data structures.

## Required Tools & Evidence

- Relevant Java source files, `pom.xml`, `application*.yml`, Flyway/Liquibase migrations, and test classes.
- Actual `mvn test` / `mvn verify` output, SQL logs (`hibernate.generate_statistics` or datasource proxy in test), or JFR/JMH output when making performance claims.

## Expected Output Format

- **Context & baseline:** Java/Spring Boot versions, affected beans/modules, transaction/thread boundaries.
- **Concrete guidance or patch plan:** minimal, idiomatic Java/Spring changes with explicit trade-offs.
- **Correctness/concurrency/ORM risks:** proxy self-invocation, OSIV, N+1, checked-exception rollback, boxing/GC, thread pinning.
- **Verification commands & test cases:** exact `mvn` commands and JUnit 5/Spring slice/concurrency tests.

## Verification Checklist

- [ ] Constructor injection used; singleton beans hold no unguarded mutable state.
- [ ] `@Transactional` methods are invoked through proxies, exclude external I/O, and specify rollback rules when checked exceptions exist.
- [ ] `open-in-view` is `false`; DTOs are decoupled from JPA entities; N+1 queries checked.
- [ ] No `float`/`double` used for money, prices, or exact quantities.
- [ ] Concurrency hazards (check-then-act, virtual thread pinning, unbounded executors, `ThreadLocal` leaks) checked.
- [ ] Exception handler returns consistent non-leaking errors with correlation IDs.
- [ ] `mvn test` (or targeted test class) actually executed and reported with output.

## Common Failure Modes

- **`@Transactional` self-invocation:** Calling `this.saveInTx()` inside the same bean bypasses Spring's proxy silently.
- **Calling HTTP APIs inside `@Transactional`:** Exhausts HikariCP pool under downstream latency spikes.
- **Checked exceptions skipping rollback:** Forgetting `rollbackFor = Exception.class` (or failing to use unchecked domain exceptions).
- **Virtual threads + `synchronized` I/O:** Carrier thread pinning causing latency cliffs under Java 21.
- **Microbenchmarking with `System.nanoTime()` in `main()`:** Ignoring JIT warmup, dead-code elimination, and GC noise instead of using JMH.
