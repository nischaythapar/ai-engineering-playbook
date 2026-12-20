# ADR-0001: Playbook Structure and Progressive Disclosure

- **Status:** Accepted (confirmed during repository initialization)
- **Date:** 2026-12-20
- **Decision Drivers:** Context-window efficiency, zero rule duplication, compatibility with installed Antigravity conventions, portability across Gemini/Claude/ChatGPT, no Python dependency.

## Context

Monolithic instruction files exceed model attention budgets (and Antigravity caps rule files at 24 KB with a 20,000-token aggregate rules budget). Additionally, standalone `.agents/workflows/*.md` is deprecated in the installed Antigravity version in favor of `.agents/skills/<name>/SKILL.md`, and workspace `.agents/mcp_config.json` is not auto-loaded by Antigravity.

## Decision

1. Keep root `AGENTS.md`, `GEMINI.md`, and `CLAUDE.md` concise with zero duplication of core rules.
2. Put policy details into `.agents/rules/*.md` and executable procedures/checklists into `.agents/skills/<name>/SKILL.md`.
3. Implement all 7 reusable workflows as native slash-command skills under `.agents/skills/` (naming the workflow version `architecture-review-workflow` to avoid colliding with the `architecture-review` specialist skill), indexed in `.agents/workflows/README.md`.
4. Document specialist roles in `agents/*.md` clearly labeled as role specifications (not auto-registered executable agents).
5. Keep `.agents/mcp_config.json` as an empty credential-free template, with integration recommendations documented separately.
6. Use POSIX shell (`scripts/validate-repo.sh`) for repository validation and CI — zero Python dependencies.

## Alternatives Considered

- **Single giant `AGENTS.md`:** Harder to maintain, wastes context on every turn, hits 24 KB cap quickly.
- **Legacy `.agents/workflows/*.md` only:** Deprecated in Antigravity; loses native `/<name>` slash-command and semantic discovery support.
- **Python validation scripts:** Explicitly excluded by repository technology preference (Java/TypeScript/shell).

## Consequences

- Clean progressive disclosure and zero duplication across AI tools.
- Every skill and workflow works natively in Antigravity and remains attachable as plain Markdown in Claude/ChatGPT.
