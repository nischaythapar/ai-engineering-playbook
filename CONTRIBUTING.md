# Contributing to AI Engineering Playbook

This repository is a living engineering operating system. Keep it crisp, accurate, non-redundant, and verified.

## What Belongs Here

- Shared engineering principles and rules that prevent repeated mistakes.
- Reusable specialist skills and workflows with concrete procedures, checklists, and failure modes.
- Architecture Decision Records (ADRs) for significant technical or repository-structure choices.
- Project specifications, implementations, benchmarks, and controlled experiments.
- Learning notes distilled from real debugging, design, and review sessions.

## What Does Not Belong Here

- Secrets, API keys, tokens, `.env` files, credentials, or personal/production data.
- Empty or placeholder Markdown files with no actionable guidance.
- Duplicated copies of `AGENTS.md` inside tool guides, skills, or role specs.
- Python as a project dependency or CI requirement.
- Unverified claims about framework APIs, IDE capabilities, or test results.

## Editing Rules, Skills, and Workflows

1. **Maintain progressive disclosure:**
   - Always-loaded root files (`AGENTS.md`, `GEMINI.md`, `CLAUDE.md`) stay concise (well below 24 KB each).
   - Detailed checklists, heuristics, and runbooks live in `.agents/rules/` and `.agents/skills/<name>/SKILL.md`.
2. **Skill requirements:** Every `SKILL.md` must have YAML frontmatter (`name` matching its directory name, `description` stating what it does and when to trigger) plus activation criteria, procedure, required tools/evidence, expected output format, verification checklist, and common failure modes.
3. **Workflow requirements:** Workflows live as slash-command skills in `.agents/skills/<name>/SKILL.md` and are indexed in `.agents/workflows/README.md`.
4. **ADRs:** For significant architectural decisions, copy [docs/templates/adr-template.md](./docs/templates/adr-template.md) into `docs/architecture-decisions/` (playbook-level) or `projects/<project>/docs/adr/` (project-level).

## Change & Verification Workflow

1. Create a short-lived topic branch (`feat/...`, `docs/...`, `fix/...`, `chore/...`).
2. Keep changes focused — avoid unrelated formatting churn.
3. Run repository validation:
   ```sh
   ./scripts/validate-repo.sh
   ```
4. For code projects, run the project's build, lint, and test suites and record exact command outputs in your PR description.
5. Do not commit or push AI-generated changes without reviewing the diff and obtaining explicit approval.
6. Use the [pull request template](./.github/pull_request_template.md).
