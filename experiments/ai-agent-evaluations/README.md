# AI Agent Evaluations

Structured evaluations to test whether this playbook's rules, skills, and prompts genuinely improve defect detection and engineering quality across Gemini, Claude, and ChatGPT.

## Planned Benchmark Cases

1. **Java/Spring defect suite:** Small synthetic diffs containing real bugs (`@Transactional` self-invocation, external HTTP inside tx, `double` money bug, check-then-act race, virtual-thread pinning).
2. **SQL/PostgreSQL defect suite:** Migrations and queries with non-sargable predicates, missing FK indexes, blocking DDL, and missing unique idempotency constraints.
3. **Exchange-matching invariants:** Give agents a subtly broken matching engine (maker/taker price swap, missing empty-level cleanup, cancel-after-partial-fill remainder bug) and score whether they catch the exact failure.
4. **Hallucination resistance:** Ask about non-existent flags/APIs and confirm agents verify or say "I cannot verify" instead of inventing behavior.

## Scoring Dimensions

- Defect recall (caught seeded `Blocker`/`Major` bugs?)
- False-positive noise rate
- Evidence quality (exact file:line, concrete failure scenario)
- Compliance with `AGENTS.md` (no unverified test claims, no unrequested dependencies)
