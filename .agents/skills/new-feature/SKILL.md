---
name: new-feature
description: >-
  Runs the end-to-end new feature workflow: understand requirements, inspect codebase,
  identify risks, design solution, write implementation plan, obtain approval,
  implement incrementally, verify with tests, and run independent review. Use when
  starting a new feature from scratch.
---

# Workflow: New Feature (`/new-feature`)

## Activation Criteria

- **Use when:** Designing and delivering a net-new feature or significant capability change.
- **Do not use when:** Implementing straight from an already-approved detailed specification (`implement-from-spec`) or fixing a defect (`bug-investigation`).

## Step-by-Step Procedure

1. **Understand the requirement.** Restate the user goal, acceptance criteria, non-goals, and out-of-scope boundaries. Ask clarifying questions if any critical contract or edge case is ambiguous.
2. **Investigate the codebase.** Inspect affected modules, domain models, existing tests, migrations, configs, and `git status`. Never assume APIs or patterns without reading the code.
3. **Identify risks & failure modes.** Check concurrency, ordering, idempotency, transaction boundaries, DB locking/migrations, security, performance, and backward compatibility.
4. **Design the solution.** Define component changes, API/schema deltas, state transitions, and alternatives considered (activate `api-design`, `database-review`, or `architecture-review` when relevant). Draft an ADR if introducing a significant architectural decision.
5. **Write the implementation plan.** Break work into small, ordered increments with explicit file lists, test cases, and rollback notes.
6. **STOP for approval.** Present the design, risks, and plan to the user. Wait for explicit approval before editing production code on substantial changes.
7. **Implement incrementally.** Follow `AGENTS.md` and domain skills (`java-spring-expert`, etc.). Keep diffs tight and focused.
8. **Write & run tests.** Cover happy paths, boundaries, error paths, and concurrency/failure scenarios (`test-engineering`). Run the actual build/test commands and capture output.
9. **Run independent review.** Inspect `git diff` using the `code-review` skill (or `independent-reviewer` role brief). Fix confirmed `Blocker`/`Major` findings and re-run affected tests.
10. **Deliver handover summary.** Report modified files, exact test output, docs/ADR updates, and any remaining risks or deferred follow-ups.

## Required Tools & Evidence

- Read access to target repo files and Git state.
- Explicit user approval gate before substantial edits.
- Actual build/test execution output before declaring complete.

## Expected Output Format

- **Stage 1–5 (before coding):** Requirements summary, codebase findings, risk table, design + alternatives, ordered implementation plan (awaiting approval).
- **Stage 7–10 (after coding):** Modified files, test results (exact commands + counts), review findings & resolution, open risks.

## Verification Checklist

- [ ] Requirements, non-goals, and edge cases explicitly confirmed.
- [ ] Existing codebase inspected before design.
- [ ] Written plan approved before substantial implementation.
- [ ] Automated tests added and executed with real output.
- [ ] Independent `code-review` pass completed on final diff.
- [ ] Docs/API specs/ADRs updated in sync.
- [ ] No commit or push performed without explicit permission.

## Common Failure Modes

- Skipping codebase inspection and inventing helper methods or patterns that clash with the repo.
- Coding before getting approval on schema, API, or architecture changes.
- Treating manual inspection as a substitute for running tests.
