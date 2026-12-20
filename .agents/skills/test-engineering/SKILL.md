---
name: test-engineering
description: >-
  Designs and implements rigorous automated test suites covering unit, integration,
  contract, property-based, concurrency, failure-injection, and regression tests.
  Use when building test strategies, adding tests for new features, strengthening
  coverage of edge cases, or fixing flaky tests.
---

# Test Engineering

## Activation Criteria

- **Use when:** Designing a test strategy, writing unit/integration/contract/property/concurrency/failure-injection tests, improving coverage on critical invariants, or remediating flaky tests.
- **Do not use when:** Only running a code review checklist without authoring or planning tests (`code-review`), or benchmarking throughput/latency (`performance-engineering`).

## Operating Procedure

1. **Map behavior & invariants to test levels.** List critical domain invariants, boundary conditions, illegal states, concurrency hazards, and integration contracts. Assign each to the lowest, fastest reliable test layer:
   - **Unit tests (JUnit 5 + AssertJ):** pure domain logic, state machines, matching rules, validation, money/tick arithmetic.
   - **Integration tests (Spring slices / real PostgreSQL via Testcontainers):** SQL queries, constraints, migrations, transactions, locking, serialization, `ProblemDetail` HTTP responses.
   - **Contract tests:** OpenAPI / JSON schema validation, backward-compatibility checks, exact error codes, idempotency header semantics.
   - **Property-based tests (e.g., jqwik):** invariants over arbitrary generated sequences (conservation of quantity, price-time priority, no crossed book after match, order replay determinism).
   - **Concurrency tests:** deterministic barriers (`CountDownLatch`, `CyclicBarrier`), parallel executor stress loops checking uniqueness, absence of lost updates, duplicate execution prevention, and deadlock freedom (with bounded timeouts).
   - **Failure injection:** simulated DB exceptions/rollbacks, timeout injection, duplicate request replay, mid-batch crash + recovery replay.
   - **Regression tests:** targeted reproducer for every confirmed bug that fails before the fix.
2. **Design clear test data & determinism.**
   - Inject `Clock`, ID/sequence generators, and random seeds so tests are deterministic and repeatable (always log the seed on property/randomized tests).
   - Use minimal, readable builders/fixtures with fictional synthetic data.
   - Avoid mocking domain objects or databases when testing SQL/transaction/lock semantics.
3. **Assert behavior, not implementation details.** Verify observable outputs, persisted state, emitted events, and invariants — avoid fragile `verify(mock, times(n))` assertions on private collaboration choreography.
4. **Eliminate flakiness.** Never rely on `Thread.sleep(...)`, wall-clock timing thresholds, shared static mutable state, test execution order, or live external networks.
5. **Execute and verify failure sensitivity.** Run the test suite and inspect results. For critical fixes or invariants, verify the test actually fails when the invariant/fix is broken.

## Required Tools & Evidence

- Requirements/spec/invariants and code under test.
- Test runner output (`mvn test` / `mvn verify` / `npm test`) showing exact counts of run, passed, failed, and skipped tests.

## Expected Output Format

```markdown
## Test Plan / Suite: <Feature / Module>

### 1. Invariants & Risk Matrix
| Risk / Invariant | Test Layer | Scenario / Edge Case | Expected Assertion |
| :--- | :--- | :--- | :--- |

### 2. Tests Added / Updated
- Path & brief description per test class

### 3. Execution Evidence
- Command(s) run, pass/fail/skip counts, notable failures or skipped tests (e.g., Docker unavailable)

### 4. Remaining Gaps
- Untested scenarios (and why) + concrete follow-up
```

## Verification Checklist

- [ ] Happy path, boundary values (0, 1, max, negative, empty), and error/rejection paths covered.
- [ ] Domain invariants verified directly (not just "no exception thrown").
- [ ] Persistence/transaction/lock behavior tested against real PostgreSQL (or flagged clearly if unavailable locally).
- [ ] Concurrency tests use explicit coordination and bounded timeouts — zero `Thread.sleep` waits.
- [ ] Property-based tests log seeds and run deterministic counts in CI.
- [ ] Regression test proven to catch the defect when applicable.
- [ ] Exact test command and observed output reported.

## Common Failure Modes

- **Mocking away the bug:** Using mocked repositories to "test" locking, unique constraints, or JPQL queries.
- **Tautological tests:** Recomputing expected output with the same formula as production code.
- **Sleeping for async completion:** Using `Thread.sleep(500)` causing slow, flaky CI runs.
- **Ignoring partial fills/boundary cases:** Testing only full fills or happy paths while missing remainders, cancels during match, and duplicates.
