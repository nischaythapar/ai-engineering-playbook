# Engineering Handbook

Practical operating guide for working as a Technical Lead directing AI coding agents inside this repository.

## 1. The Human-in-the-Loop Operating Model

AI agents accelerate exploration, drafting, implementation, and verification — **the human engineer owns judgment, invariants, architecture decisions, and merges.**

| Phase | Human Technical Lead | AI Agent |
| :--- | :--- | :--- |
| Scoping & Requirements | Defines goals, constraints, non-goals, risk tolerance | Clarifies ambiguities, lists assumptions |
| Design & ADRs | Approves trade-offs and `Accepted` status | Maps boundaries, compares alternatives, drafts ADRs |
| Implementation | Reviews plan before substantial edits | Writes minimal code + tests following skills & rules |
| Verification | Checks evidence, runs critical checks when needed | Executes commands, reports exact pass/fail/skip output |
| Review | Final merge/commit/push approval | Runs adversarial read-only review (`independent-reviewer`) |
| Learning | Answers quiz questions & explains concepts back | Runs `/learning-session` on real code & failure modes |

## 2. Picking the Right Tool for the Task

| Tool | Best Use | Attachment Pattern |
| :--- | :--- | :--- |
| **Antigravity IDE + Gemini Pro** | Multi-file implementation, test runs, diffs, slash workflows (`/new-feature`, `/bug-investigation`) | Auto-discovers `AGENTS.md`, `GEMINI.md`, `.agents/skills/` |
| **Claude Free** | Focused second-opinion reviews, design critique, ADR drafting, learning quizzes | Attach `AGENTS.md` + 1 skill/role file + targeted snippet (see [CLAUDE.md](../../CLAUDE.md)) |
| **ChatGPT** | Brainstorming trade-offs, explaining unfamiliar specs, alternative comparison | Paste concise problem + constraints + exact question |

## 3. Definition of Done (All Projects)

1. Requirement or spec acceptance criteria met without silent contract changes.
2. Concurrency, failure, idempotency, transaction, and security risks addressed.
3. Automated tests added and executed — exact output recorded.
4. Independent review (`code-review`) completed with `Blocker`/`Major` findings resolved.
5. Documentation, API specs, and ADRs match actual implemented behavior.
6. `./scripts/validate-repo.sh` passes.
