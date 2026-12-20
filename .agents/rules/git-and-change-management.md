# Git and Change Management

Rules for version control hygiene, reviewability, and safe mutations.

## 1. Permissions & Safety Gates

- **Never commit, amend, tag, rebase published branches, force-push, or push without explicit user permission.**
- Before destructive operations (`rm -rf`, `git reset --hard`, `git clean -fd`, `git checkout --`, dropping tables/volumes), stop and ask with the exact impact listed.
- Inspect `git status` and `git diff` before starting substantial work and again before concluding.
- Never overwrite or discard uncommitted user changes without confirmation.

## 2. Branching & Commit Conventions

- Keep `main` always in a validated, working state.
- Use short-lived descriptive branches: `feat/<topic>`, `fix/<topic>`, `docs/<topic>`, `chore/<topic>`, `exp/<topic>`.
- Follow Conventional Commits when commits are authorized:
  - `feat(scope): add idempotency key persistence`
  - `fix(matching): prevent duplicate fill emission on cancel race`
  - `docs(adr): record single-writer engine decision`
  - `test(order-book): add property test for price-time priority`
- Keep each change set small and focused on one logical outcome. Do not mix refactors, formatting sweeps, and behavior changes in one PR.

## 3. Diff Discipline

- Prefer minimal, targeted diffs that match surrounding style.
- Do not add unused files, commented-out code, speculative feature flags, or debug print statements.
- Update affected docs, ADRs, OpenAPI/API specs, and migration files in the **same** change as the behavior change.

## 4. Pull Request & Handover Summary

Every proposed change summary must include:

1. **Intent & scope:** what changed and why.
2. **Files modified/created/deleted.**
3. **Key trade-offs or behavior changes.**
4. **Verification evidence:** exact commands run and results (plus anything not run and why).
5. **Rollback / migration notes** when schemas, configs, or public contracts change.
