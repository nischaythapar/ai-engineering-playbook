# AI PR Reviewer (Roadmap Stub)

**Status:** Planned — not started.

## Intended Scope

An automated pull-request review assistant tailored to Java 21+ / Spring Boot / PostgreSQL diffs, grounded in this repository's [code-review](../../.agents/skills/code-review/SKILL.md) and [security-review](../../.agents/skills/security-review/SKILL.md) skills.

## Future Design Questions (Before Starting)

1. Implementation stack: Java/Spring Boot service or TypeScript GitHub Action?
2. Prompt-injection hardening when parsing untrusted PR descriptions, comments, and diffs.
3. Evaluation dataset: seeded diffs with known concurrency, `@Transactional`, N+1, and security bugs (tracked in [experiments/ai-agent-evaluations/](../../experiments/ai-agent-evaluations/README.md)).
4. Signal-to-noise bar: precision/recall targets so review comments help rather than spam.

Do not scaffold application code here until requirements and an ADR are approved via `/new-feature`.
