# AI Engineering Playbook

A production-oriented AI engineering operating system for designing, building, testing, debugging, reviewing, and operating backend and distributed software systems — centered on **Java 21+, Spring Boot, PostgreSQL, TypeScript, and shell scripting** (no Python project dependencies).

## Purpose

This repository keeps AI-assisted workflows maintainable, version-controlled, and grounded in engineering rigor:

- **Shared instructions** (`AGENTS.md`, `.agents/rules/`) so every AI tool follows the same invariants.
- **Tool-specific entry points** (`GEMINI.md`, `CLAUDE.md`) tailored to Google Antigravity IDE / Gemini Pro and Claude Free without duplicating core rules.
- **Reusable specialist skills & slash workflows** (`.agents/skills/`) using progressive disclosure.
- **Documented specialist role specs** (`agents/`) defining clear ownership, boundaries, and handovers.
- **Templates, handbook & ADRs** (`docs/`) for durable engineering decisions and learning.
- **Real engineering projects** (`projects/`), starting with a full specification for an educational electronic trading exchange simulator.
- **Controlled experiments** (`experiments/`) for concurrency, messaging, database performance, and agent evaluations.
- **Automated verification** (`scripts/validate-repo.sh` and `.github/workflows/validate.yml`).

## Repository Layout

```text
.
├── AGENTS.md                  # Always-on shared rules (concise)
├── GEMINI.md                  # Gemini Pro & Antigravity IDE guide
├── CLAUDE.md                  # Claude Free / chat-only guide
├── CONTRIBUTING.md            # Maintenance, ADR, PR & quality workflow
├── .env.example               # Placeholder template (no real secrets)
├── .agents/
│   ├── rules/                 # Detailed policy rules (4 files)
│   ├── skills/                # 9 specialist skills + 7 workflow skills (SKILL.md)
│   ├── workflows/             # Workflow index & Antigravity deprecation note
│   └── mcp_config.json        # Credential-free MCP template (not auto-loaded)
├── agents/                    # 7 specialist agent role specifications
├── docs/
│   ├── engineering-handbook/  # Core engineering standards & AI operating guide
│   ├── architecture-decisions/# Playbook ADRs & ADR template
│   ├── learning/              # Study roadmap & session notes
│   ├── research/              # Technical research & MCP recommendations
│   └── templates/             # RFC, spec, PR review, postmortem, experiment
├── projects/
│   ├── etrading-exchange-simulator/  # Full specs & ADRs (no app code yet)
│   ├── rssb-attendance/              # Stub referencing standalone repo
│   └── ai-pr-reviewer/               # Roadmap stub
├── experiments/               # Structured lab briefs (4 areas)
├── scripts/
│   └── validate-repo.sh       # POSIX shell repository validator
└── .github/                   # CI validation, PR & issue templates
```

## Quick Start

### 1. Local Verification

Run the built-in structural validator (requires only POSIX shell):

```sh
./scripts/validate-repo.sh
```

### 2. Using With Google Antigravity IDE

1. Open this repository root in Antigravity IDE.
2. Antigravity automatically discovers `AGENTS.md`, `GEMINI.md`, and `.agents/skills/*/SKILL.md`.
3. Invoke any specialist skill or workflow via `/<skill-name>` in chat (for example `/new-feature`, `/bug-investigation`, `/review-pull-request`, or `/learning-session`).
4. Note: `.agents/workflows/*.md` is deprecated in current Antigravity versions; all 7 workflows are registered as native skills under `.agents/skills/`. See [.agents/workflows/README.md](./.agents/workflows/README.md).
5. Note: `agents/*.md` are reference specifications, **not** auto-registered executable agents. Instantiate them explicitly as runtime subagents when needed.

### 3. Using With ChatGPT or Claude Free

1. Attach `AGENTS.md` plus only the specific `.agents/skills/<name>/SKILL.md` or `agents/<role>.md` relevant to your task.
2. Follow [CLAUDE.md](./CLAUDE.md) for keeping prompts bounded and outputs structured.

### 4. Recommended Tooling

| Tool | Purpose |
| :--- | :--- |
| Java 21+ & Maven 3.9+ | Backend projects and JVM benchmarks |
| Node.js 20+ & npm | React / TypeScript / Vite frontends |
| Docker & Docker Compose | Local PostgreSQL and Testcontainers (install when implementing projects) |
| GitHub CLI (`gh`) | Optional PR inspection and workflow checks |

## Active Projects

- **[etrading-exchange-simulator](./projects/etrading-exchange-simulator/README.md):** Educational electronic trading exchange simulator (fictional instruments, synthetic data, no live brokers). Currently at **approved-for-review specification stage**.
- **[rssb-attendance](./projects/rssb-attendance/README.md):** Stub pointing to the separate attendance project workspace (no private data stored here).
- **[ai-pr-reviewer](./projects/ai-pr-reviewer/README.md):** Planned developer-productivity project stub.

## Security & Git Hygiene

- Never commit secrets, `.env` files, private keys, or personal data.
- See [.agents/rules/security.md](./.agents/rules/security.md) and [docs/research/mcp-recommendations.md](./docs/research/mcp-recommendations.md).
- Always run `./scripts/validate-repo.sh` before requesting review or committing.
