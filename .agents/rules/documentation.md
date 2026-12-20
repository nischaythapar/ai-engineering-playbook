# Documentation Rules

Standards for keeping technical documentation high-signal, maintainable, and trustworthy.

## 1. Core Standards

- Write for an engineer or coding agent who has **not** seen the conversation history.
- Every document must be actionable and concrete — no filler paragraphs, vague slogans, or empty stub files.
- Keep a **single source of truth**: link to canonical docs (`AGENTS.md`, ADRs, `API_SPEC.md`) instead of copy-pasting content across files.
- Use clear status headers when a document represents a decision or plan: `Draft`, `Proposed`, `Accepted`, `Superseded by <link>`, or `Deprecated`.

## 2. Progressive Disclosure Budget

- `AGENTS.md`, `GEMINI.md`, `CLAUDE.md`: concise indexes and hard rules (target ≤ 6 KB; hard cap 24 KB in Antigravity).
- `.agents/rules/*.md`: policy details grouped by concern.
- `.agents/skills/<name>/SKILL.md`: executable procedures, checklists, and failure modes.
- `docs/`: deep design docs, ADRs, handbook guides, and templates.

## 3. Formatting & Links

- Use relative Markdown links inside the repository (e.g., `[AGENTS.md](../../AGENTS.md)`) so links work on GitHub and locally.
- Use explicit Mermaid diagrams (`flowchart`, `sequenceDiagram`, `stateDiagram-v2`, `erDiagram`) only where they clarify boundaries, lifecycles, or data flow.
- Specify units, formats, and edge cases explicitly (e.g., `price_ticks: long`, UTC ISO-8601 timestamps, `LIMIT`/`MARKET` semantics, error HTTP statuses).
- Include exact copy-pasteable commands for builds, tests, migrations, and validations.

## 4. Keeping Docs Honest

- Never document an unimplemented feature as already shipped — distinguish `Planned`, `In Progress`, and `Implemented`.
- Never claim a configuration, workflow, agent, or MCP server is active unless verified against the installed runtime/docs.
- When code changes invalidate a doc or ADR, update the doc or add a superseding ADR in the same PR.
