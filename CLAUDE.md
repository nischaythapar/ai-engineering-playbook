# CLAUDE.md

Tool-specific instructions for **Claude** (including Claude Free web/desktop workflows).

All repository engineering standards live in [AGENTS.md](./AGENTS.md). Read and follow `AGENTS.md` first; this file covers only Claude-specific context management.

## Working With Limited Context Windows (Claude Free)

Because Claude Free sessions have tighter message and context limits than IDE-integrated agents:

1. **Front-load only relevant files.** Attach `AGENTS.md` plus the specific `.agents/skills/<name>/SKILL.md`, `agents/<role>.md`, or project doc needed for the task — do not paste the entire repository.
2. **Work in single bounded slices.** Ask for one design decision, one class/endpoint review, one SQL query analysis, or one ADR draft per turn.
3. **Require structured outputs.** Request the exact output format defined in the activated skill (findings table, invariants, trade-offs, test cases, verification checklist) so output can be pasted straight into PRs or docs.
4. **No silent execution claims.** In chat-only Claude sessions, you have no shell or filesystem access: never claim code compiles, tests pass, or files were updated. Provide exact commands and patch instructions for the developer to run locally.
5. **Preserve repo conventions.** Do not introduce Python dependencies, skip tests, omit error/concurrency analysis, or propose unrequested distributed infrastructure (Kafka, Redis, microservices) without explicit trade-off justification.

## Recommended Prompt Starter

```text
Follow AGENTS.md and the attached skill/role file.
Scope: <exact module/file/question>
Goal: <single concrete outcome>
Constraints: <Java 21+, Spring Boot, Maven, PostgreSQL; no unverified APIs>
Return: <expected output format from the skill>
```

## Key Paths

- Shared principles: `AGENTS.md`
- Detailed policies: `.agents/rules/`
- Skills & workflows: `.agents/skills/<name>/SKILL.md` (index: `.agents/workflows/README.md`)
- Specialist role briefs: `agents/`
- Templates & ADRs: `docs/templates/`, `docs/architecture-decisions/`
- Primary project specs: `projects/etrading-exchange-simulator/docs/`
