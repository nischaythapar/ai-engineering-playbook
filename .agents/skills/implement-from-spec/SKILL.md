---
name: implement-from-spec
description: >-
  Executes implementation strictly from an approved specification: reads the spec
  and ADRs, decomposes ordered tasks, implements incrementally with tests, runs
  review, and updates documentation. Use when building from finalized PRD/design docs.
---

# Workflow: Implement From Spec (`/implement-from-spec`)

## Activation Criteria

- **Use when:** An approved specification (PRD, `SYSTEM_DESIGN.md`, `API_SPEC.md`, RFC, or issue spec) already exists and you are ready to implement a defined slice or milestone.
- **Do not use when:** Requirements are still vague or unapproved (`new-feature` or `architecture-review-workflow`).

## Step-by-Step Procedure

1. **Read the approved specification end-to-end.** Read the target spec, related ADRs, nested project `AGENTS.md`, and referenced API/schema contracts. Flag any contradictions, ambiguities, or missing edge cases **before** coding — never silently invent contract behavior.
2. **Verify repository state.** Inspect existing code, tests, build config, and `git status` to confirm what is already implemented vs. missing.
3. **Decompose into ordered vertical tasks.** Produce a small task list where each step ends in a compiling, testable state (e.g., domain model → engine/service → migration & repository → API controller → integration/concurrency tests → docs sync).
4. **Implement incrementally.** Build one task at a time following domain invariants and skills (`java-spring-expert`, `database-review`, `api-design`). Avoid gold-plating or scope creep beyond the spec.
5. **Test continuously.** Add unit, integration, contract, and concurrency tests matching `TEST_STRATEGY.md` (`test-engineering`). Run verification commands after each meaningful slice.
6. **Run review pass.** Inspect the complete `git diff` against the spec acceptance criteria and the `code-review` checklist. Fix defects before concluding.
7. **Update documentation.** Update spec status (`Planned` → `Implemented` or milestone check), README build/run notes, and OpenAPI/migration notes if clarified during implementation.
8. **Report completion.** List implemented tasks, modified files, exact test/build outputs, and any spec deviations or deferred items.

## Required Tools & Evidence

- Path to approved spec + related ADRs.
- Passing build and test command output covering the implemented slice.

## Expected Output Format

```markdown
## Implementation Report: <Spec / Milestone>

### 1. Tasks Completed (vs. Spec)
- [x] Task 1 ...

### 2. Files Created / Modified
### 3. Deviations or Clarifications Needed From Spec
### 4. Verification Output (Exact Commands & Counts)
### 5. Review Findings & Open Risks
```

## Verification Checklist

- [ ] Every acceptance criterion in the target spec slice is mapped to code and tests.
- [ ] Contradictions in the spec were surfaced rather than guessed silently.
- [ ] Zero unrequested scope creep or speculative dependencies added.
- [ ] All relevant automated tests executed and outputs reported accurately.
- [ ] Docs updated to reflect actual implemented status.

## Common Failure Modes

- Guessing ambiguous contract details (error codes, rounding, cancel semantics) without asking.
- Implementing the entire project in one giant unverified commit/diff instead of incremental slices.
- Leaving the spec outdated when small realities change during coding.
