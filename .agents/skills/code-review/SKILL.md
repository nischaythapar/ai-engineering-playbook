---
name: code-review
description: >-
  Performs a structured, prioritized engineering code review focused on correctness,
  maintainability, race conditions, transactions, security, performance, test coverage,
  and operational risks. Use when reviewing pull requests, local git diffs, or completed
  implementations before merge.
---

# Code Review

## Activation Criteria

- **Use when:** Reviewing a PR, commit range, local `git diff`, or newly written code before acceptance/merge.
- **Do not use when:** Asked to design a system from scratch (`architecture-review`) or rewrite the feature directly (reviewers report defects without silently replacing the author's implementation unless asked).

## Operating Procedure

1. **Understand intent & scope.** Read the PR description/spec, linked issue, and list of changed files. Confirm the diff addresses the stated problem without unrelated churn.
2. **Trace affected execution paths.** Read enough surrounding context (callers, callees, DB schema, config, tests) to verify real behavior — never review diff hunks in isolation.
3. **Check correctness & invariants.**
   - Off-by-one errors, null/empty/zero/negative handling, boundary conditions, integer overflow, decimal/tick rounding, illegal state transitions, wrong exception mapping.
   - Verify changed behavior matches docs, API contracts, and ADRs.
4. **Check concurrency & transactions.**
   - Check-then-act races, shared mutable state, lock ordering/deadlocks, duplicate processing, missing idempotency, `@Transactional` self-invocation, external I/O inside DB transactions, wrong rollback rules.
5. **Check security.**
   - Authn/authz bypasses, IDOR, injection (SQL/JPQL/shell/template), missing validation, hardcoded secrets, PII/token logging, DoS/unbounded memory or page sizes.
6. **Check performance & reliability.**
   - N+1 queries, missing indexes, unbounded collections/queues, loops doing remote/DB calls, excessive allocations on hot paths, missing timeouts/retries/backoff, resource leaks (`AutoCloseable`, streams, connections).
7. **Check maintainability & simplicity.**
   - Naming clarity, cohesive functions, dead code, unnecessary abstractions/dependencies, comments explaining *why* rather than restating *what*, consistency with repo conventions.
8. **Check test coverage & evidence.**
   - Confirm new logic has meaningful assertions (happy path + edge + failure + concurrency where relevant), bug fixes have regression tests, and claimed verification outputs are attached.
9. **Check operational readiness.**
   - Logging/metrics for new failure paths, migration backward compatibility, config defaults, rollback safety.
10. **Deliver prioritized, actionable findings.** Separate blocking defects from optional nits; cite exact file and line ranges. Do not nitpick style already handled by formatters.

## Required Tools & Evidence

- `git diff` / PR diff, surrounding source files, related migrations/tests/specs, and reported test execution output.

## Expected Output Format

```markdown
## Code Review Summary: <PR / Diff>

**Verdict:** Approve | Approve with minor notes | Request changes | Blocked (missing context/tests)
**Risk Level:** Low | Medium | High

### Prioritized Findings
| Severity | File:Line | Issue & Failure Scenario | Suggested Direction |
| :--- | :--- | :--- | :--- |

- Severity definitions:
  - `Blocker`: data loss, security vulnerability, broken invariant, crash, or failing build.
  - `Major`: race condition, transaction bug, missing validation/idempotency, serious perf flaw, missing critical test.
  - `Minor`: clarity, small edge case, localized maintainability issue.
  - `Nit`: optional polish.

### Test & Operational Assessment
### Positive Observations / Trade-Offs Worth Noting
```

## Verification Checklist

- [ ] Intent, scope, and surrounding callers inspected (not just raw diff lines).
- [ ] Correctness, edge cases, concurrency, and transaction boundaries explicitly evaluated.
- [ ] Security, performance, resource leaks, and operational risks checked.
- [ ] Test assertions verified for strength (not just line count).
- [ ] Every finding cites exact location, concrete failure scenario, and severity.
- [ ] Unverified areas (e.g., tests not run) explicitly called out.

## Common Failure Modes

- **Style-only reviewing:** Flagging naming tweaks while missing a `@Transactional` bug or race condition.
- **Diff-tunnel vision:** Missing broken callers or schema mismatches outside the edited lines.
- **Prescribing rewrites without evidence:** Blocking a simple working PR for speculative abstractions.
- **Rubber-stamping:** Approving code without checking edge cases, error paths, or test evidence.
