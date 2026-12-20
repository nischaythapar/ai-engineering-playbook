# AGENTS.md

Shared engineering instructions for every AI agent and contributor working in `ai-engineering-playbook`.

## Core Principles

1. **Correctness before speed.** Prove invariants and edge cases before optimizing or rushing edits.
2. **Understand before modifying.** Inspect the repository structure, existing code, tests, configs, and Git state before proposing or editing anything.
3. **Never invent APIs or behavior.** Verify libraries, classes, CLI flags, schemas, and framework semantics against source code or authoritative docs. State uncertainty explicitly.
4. **Never silently change architecture or contracts.** Surface breaking API, schema, domain-invariant, concurrency, or architectural changes before implementing them.
5. **Prefer simple, maintainable designs.** Choose the smallest clear abstraction that solves the requirement. Avoid speculative frameworks and premature distribution.
6. **Explain trade-offs.** Document why an approach was chosen, what alternatives were rejected, and what operational cost it carries.
7. **Test every feature and bug fix.** New behavior requires automated tests; bug fixes require regression tests that fail before the fix.
8. **Never claim verification without evidence.** Only report tests, builds, linters, or checks as passing after actually running them and capturing the command output.
9. **Design for concurrency and failure.** Always analyze race conditions, ordering, idempotency, partial failure, retries, timeouts, and recovery paths.
10. **Avoid unnecessary dependencies.** Default to the JDK, existing frameworks, standard browser APIs, and POSIX shell. Do not add Python as a project dependency or requirement.
11. **Protect secrets and sensitive data.** Never commit, log, hardcode, or echo credentials, tokens, private keys, `.env` files, or personal data.
12. **Ask before destructive operations.** Get explicit confirmation before deleting data/files, overwriting uncommitted work, resetting Git history, running destructive migrations, or dropping state.
13. **Never commit or push without explicit permission.** Leave Git mutations requiring commits, tags, force operations, or pushes to explicit user approval.

## Required Working Loop

- **Before substantial edits:** Read relevant files, check `git status` and diffs, and present a concise written plan (scope, files to change, risks, verification plan).
- **During implementation:** Make focused, incremental changes aligned with repository conventions. Keep comments focused on *why* (invariants, trade-offs), not *what*.
- **Before declaring done:** Run the relevant verification commands and report:
  1. Summary of changes and modified file paths.
  2. Exact commands executed and observed results (pass/fail/skipped).
  3. Any unverified behavior, assumptions, or follow-up risks.

## Progressive Disclosure Map

Keep this file concise. Load specialized guidance only when relevant:

- **Detailed rules:** `.agents/rules/` (`engineering-principles.md`, `security.md`, `git-and-change-management.md`, `documentation.md`)
- **Specialist skills & slash workflows:** `.agents/skills/<name>/SKILL.md` (see `.agents/workflows/README.md` for workflow index)
- **Role specifications:** `agents/` (documentation specs; not auto-registered executable agents)
- **Architecture decisions & templates:** `docs/architecture-decisions/`, `docs/templates/`
- **Project-specific rules:** Nested `AGENTS.md` inside each project directory (e.g., `projects/etrading-exchange-simulator/AGENTS.md`) overrides or narrows defaults for that project.
