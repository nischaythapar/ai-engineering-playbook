---
name: debugging-investigator
description: >-
  Guides disciplined root-cause debugging through reproduction, evidence collection,
  execution-flow tracing, hypothesis testing, minimal fixes, regression tests, and
  verification. Use when investigating bugs, flaky tests, unexpected exceptions,
  race conditions, crashes, or production incidents.
---

# Debugging Investigator

## Activation Criteria

- **Use when:** Investigating any failing test, defect, exception, data corruption, intermittent flake, deadlock, crash, or regression.
- **Do not use when:** Adding net-new features (`new-feature` / `implement-from-spec`) or purely tuning an already-correct hot path (`performance-engineering`).

## Operating Procedure

1. **Reproduce deterministically.** Capture exact inputs, environment, config, command, seed/data state, and observed vs. expected behavior. If intermittent, note frequency and conditions (concurrency level, timing, ordering, GC, locale, timezone).
2. **Collect primary evidence before theorizing.** Gather full stack traces (root `Caused by`), logs with correlation IDs, HTTP request/response payloads (redacted), DB state/query plans, thread dumps (`jcmd <pid> Thread.print`), or `git diff` / `git log` for regressions.
3. **Narrow the blast radius.** Check `git bisect` or recent commits; compare working vs. failing inputs; isolate the smallest module or test case that still reproduces the bug.
4. **Trace execution flow.** Follow the actual code path line-by-line from entry point through validation, transaction/lock boundaries, state transitions, and persistence — verify assumptions against code, not memory.
5. **Form & test falsifiable hypotheses.** Write down 2–3 ranked hypotheses. For each, state:
   - What must be true if the hypothesis holds.
   - The smallest experiment/log/assertion/test that confirms or refutes it.
   Discard refuted hypotheses explicitly rather than stacking speculative fixes.
6. **Confirm root cause (not just symptom).** Explain the exact causal chain from trigger to failure, including why existing tests missed it.
7. **Write a failing regression test first.** Add a minimal automated test that reproduces the defect before applying the fix (for concurrency bugs, use deterministic barriers/`CountDownLatch` or repeated stress harnesses).
8. **Apply the minimal fix.** Fix the root cause without unrelated refactoring or silencing errors (`catch (Exception ignored)`).
9. **Verify thoroughly.** Re-run the regression test plus affected unit/integration suites; inspect the final diff for unintended side effects.

## Required Tools & Evidence

- Repro command and raw error/failure output.
- Relevant source files, test files, configs, and recent Git history.
- For JVM hangs/deadlocks/memory: thread dumps, heap summaries, or JFR recordings.
- Regression test output proving **fail before fix → pass after fix**.

## Expected Output Format

```markdown
## Investigation Report: <Issue Title>

### 1. Problem & Reproduction
- Expected vs. Actual: ...
- Exact repro command / conditions: ...

### 2. Evidence Collected
- Key log lines, stack trace root cause, DB/state observations, recent changes

### 3. Hypotheses Tested
| Hypothesis | Test Performed | Result (Confirmed / Refuted) |
| :--- | :--- | :--- |

### 4. Root Cause
- Exact causal chain + why existing tests did not catch it

### 5. Fix & Regression Test
- Files changed and why this fix is minimal
- Verification command(s) and output (before/after)

### 6. Follow-Up Prevention
- Related code paths at risk, monitoring/alerts, or invariant checks
```

## Verification Checklist

- [ ] Bug reproduced (or explicitly documented as non-reproduced with next diagnostic step).
- [ ] Root cause proven by evidence — not guesswork.
- [ ] Regression test failed before fix and passes after fix.
- [ ] Fix addresses root cause without hiding symptoms or swallowing exceptions.
- [ ] Related edge cases / sibling paths checked for the same bug class.
- [ ] No leftover debug logging, temporary files, or broad refactors in the diff.

## Common Failure Modes

- **Shotgun debugging:** Editing multiple files at once hoping the symptom disappears.
- **Fixing the symptom:** Adding a null check or `try/catch` without asking how the invalid state arose.
- **Trusting stale logs/repros:** Debugging against the wrong branch, stale build output, or mismatched config.
- **Sleeping in flaky tests:** Adding `Thread.sleep(...)` instead of proper synchronization or clock injection.
- **Stopping at the first green run** for a race condition without stressing the interleaving.
