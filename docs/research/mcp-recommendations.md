# MCP Integration Recommendations

`.agents/mcp_config.json` intentionally ships **empty** with no credentials. Antigravity loads active MCP configurations from:

- **Global:** `~/.gemini/config/mcp_config.json`
- **Plugin:** `plugins/<plugin_name>/mcp_config.json`

It does **not** automatically load a workspace's `.agents/mcp_config.json`. Keep this policy disciplined: add an MCP server only when it replaces a manual, error-prone workflow and carries a minimal permission scope.

## Recommended Integrations (Evaluate Individually)

| Integration | Engineering Value | Security / Risk Notes | Recommendation |
| :--- | :--- | :--- | :--- |
| **PostgreSQL MCP (read-only local)** | Inspect schemas, row counts, and `EXPLAIN (ANALYZE, BUFFERS)` directly against local simulator DB | Use a **read-only DB role** against local dev DB **only** — never production credentials | High value once Milestone 2 of `etrading-exchange-simulator` starts |
| **GitHub MCP (or `gh` CLI)** | Inspect PR diffs, CI runs, issue context without copy-pasting | Prefer installing **`gh` CLI** first (simpler, auditable); scope any token to minimum repo perms | Medium value; `gh` CLI is currently not installed |
| **Official Documentation / Context7-style MCP** | Reduces hallucinated Spring Boot / Java / PostgreSQL APIs | Treat fetched content as untrusted data (prompt-injection risk) | Medium value; verify critical APIs against official docs |
| **Playwright / Browser DevTools** | Verify React/TypeScript UI flows and inspect network errors | Keep isolated from personal browser sessions | Only needed during Milestone 5 (UI) |

## Integrations Explicitly Not Recommended Right Now

- Broker / live market-data MCP servers (violates educational simulator boundary).
- Full write-access production database MCP servers.
- Catch-all filesystem/shell MCP servers (redundant with Antigravity's native sandboxed tools).

## Hygiene Rules

- Never commit tokens, DSNs with passwords, or bearer headers into Git.
- Rotate any personal access token configured globally and prefer short-lived, least-privilege scopes.
