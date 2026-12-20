# GEMINI.md

Tool-specific instructions for **Google Gemini Pro** and **Google Antigravity IDE / Antigravity 2.0**.

Shared engineering rules live in [AGENTS.md](./AGENTS.md). Follow them first; this file adds only Gemini/Antigravity operational conventions.

## Antigravity Customization Loading

- **Always-on root rules:** `AGENTS.md` and `GEMINI.md` are discovered hierarchically up to the repository root (no YAML frontmatter; keep concise, under 24 KB each).
- **Detailed policy rules:** Read the relevant file in `.agents/rules/` before making changes in that area.
- **Skills & slash workflows:** All specialist skills and the 7 reusable workflows live in `.agents/skills/<name>/SKILL.md` with YAML frontmatter (`name`, `description`). Legacy `.agents/workflows/*.md` is deprecated in Antigravity, so workflows are implemented as skills to support `/<name>` invocation and progressive disclosure. See [.agents/workflows/README.md](./.agents/workflows/README.md).
- **MCP config:** `.agents/mcp_config.json` is a **credential-free template**. Antigravity loads active MCP configs from `~/.gemini/config/mcp_config.json` (global) or `plugins/<name>/mcp_config.json` (plugin), not automatically from workspace `.agents/mcp_config.json`.
- **Role specs:** Files in `agents/*.md` are reference specifications for humans and prompt delegation; they are not auto-registered as executable Antigravity subagents. Instantiate runtime subagents explicitly when multi-agent execution is needed.

## Working Style in Antigravity & Gemini

- Use **Planning Mode** (or present an explicit written plan) for multi-file features, refactors, schema migrations, or architectural changes before editing.
- Keep terminal commands **sandbox-first** and avoid unnecessary shell wrappers (`env`, `eval`, `xargs`, command substitution) so approvals stay predictable.
- Prefer interactive inspection and verified CLI output over assumptions; never cite unexecuted commands or unverified docs.
- When working inside a subproject (e.g., `projects/etrading-exchange-simulator/`), check and obey its nested `AGENTS.md` alongside this root guide.
- Use Gemini Pro / long context selectively: inspect targeted files and line ranges rather than dumping entire directories into prompts.
