---
name: review-pull-request
description: >-
  Runs the pull request review workflow: inspects diff, understands affected modules,
  checks correctness, security, performance, transactions, and test coverage, and
  produces prioritized review findings without modifying code. Use for PR reviews.
---

# Workflow: Pull Request Review (`/review-pull-request`)

## Activation Criteria

- **Use when:** Reviewing a pull request, branch comparison, commit range, or local uncommitted diff before merge.
- **Constraint:** Read-only by default — do **not** rewrite or patch code unless explicitly asked.

## Step-by-Step Procedure

1. **Inspect PR metadata & diff.** Read PR description/linked issue (if supplied) and run `git diff <base>...HEAD` (or `git diff` for local changes) plus `git status` to list every touched file.
2. **Understand affected modules.** Read callers, callees, domain invariants, migrations, API specs, and tests surrounding the changed lines.
3. **Evaluate correctness & contract compliance.** Check business rules, edge cases, state transitions, error contracts, backward compatibility, and doc/ADR alignment.
4. **Evaluate concurrency & transactions.** Look for races, missing idempotency, lock ordering issues, `@Transactional` pitfalls, and dual writes.
5. **Evaluate security.** Run through [security-review](../security-review/SKILL.md) checks: authn/authz, IDOR, injection, secrets/PII, logging, dependencies, abuse limits.
6. **Evaluate performance & reliability.** Check N+1 queries, index impact, unbounded memory/queues, timeouts, allocations, and resource cleanup.
7. **Evaluate test coverage & evidence.** Verify new behavior and bug fixes have strong automated tests and reported execution evidence (run tests locally only if appropriate and asked/safe).
8. **Deliver prioritized findings.** Format output using [code-review](../code-review/SKILL.md), separating `Blocker` / `Major` / `Minor` / `Nit` with exact file/line references and explicit verdict.

## Required Tools & Evidence

- Branch/PR diff, affected repository files, related specs/ADRs, and test output claims.

## Expected Output Format

Use the `Code Review Summary` format defined in [code-review](../code-review/SKILL.md).

## Verification Checklist

- [ ] Every changed file accounted for (including migrations, configs, CI, docs).
- [ ] Surrounding callers/contracts checked beyond raw diff hunks.
- [ ] Correctness, concurrency/tx, security, performance, and tests all reviewed.
- [ ] Clear verdict (`Approve`, `Approve with minor notes`, `Request changes`, `Blocked`).
- [ ] No unauthorized edits made to the branch under review.

## Common Failure Modes

- Rubber-stamping large PRs without checking invariants or tests.
- Flagging trivial formatting nits while missing real defects.
- Implementing unsolicited fixes during a review request.
