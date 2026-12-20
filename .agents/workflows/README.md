# Workflows Index

## Important Antigravity Convention Note

In current Google Antigravity versions, standalone `.agents/workflows/*.md` files are **deprecated** in favor of **Skills** (`.agents/skills/<name>/SKILL.md`), which provide:

- First-class `/<name>` slash-command invocation in chat.
- Semantic discovery by the agent when relevant.
- Multi-file support (scripts, references, templates).

Accordingly, all 7 reusable workflows are implemented as native skills under `.agents/skills/` and indexed below:

| Workflow | Slash Command | Skill File | Primary Use |
| :--- | :--- | :--- | :--- |
| New Feature | `/new-feature` | [SKILL.md](../skills/new-feature/SKILL.md) | End-to-end feature design, approval, implementation, tests, review |
| Bug Investigation | `/bug-investigation` | [SKILL.md](../skills/bug-investigation/SKILL.md) | Reproduce → evidence → hypotheses → root cause → fix → regression test |
| Architecture Review | `/architecture-review-workflow` | [SKILL.md](../skills/architecture-review-workflow/SKILL.md) | Full architecture review workflow culminating in an approved ADR |
| Implement From Spec | `/implement-from-spec` | [SKILL.md](../skills/implement-from-spec/SKILL.md) | Incremental delivery strictly from an approved PRD/design/API spec |
| Pull Request Review | `/review-pull-request` | [SKILL.md](../skills/review-pull-request/SKILL.md) | Prioritized read-only review of PR/diff across all quality dimensions |
| Release Readiness | `/release-readiness` | [SKILL.md](../skills/release-readiness/SKILL.md) | Go/No-Go checklist across tests, migrations, configs, security, rollback |
| Learning Session | `/learning-session` | [SKILL.md](../skills/learning-session/SKILL.md) | Walkthrough, trade-offs, failure modes, interactive quiz, study gaps |

> **Naming note:** `architecture-review-workflow` avoids colliding with the core specialist skill [architecture-review](../skills/architecture-review/SKILL.md).

## Using Outside Antigravity (ChatGPT / Claude Free)

Attach `AGENTS.md` plus the matching `SKILL.md` file above and ask the model to follow its numbered procedure step-by-step.
