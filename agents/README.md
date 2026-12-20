# Specialist Agent Role Specifications

> **Important:** These Markdown files are **documented role specifications**, **not** auto-registered executable Antigravity custom agents. In this Antigravity version, workspace `.agents/` auto-discovers rules (`AGENTS.md`/`GEMINI.md`) and skills (`.agents/skills/*/SKILL.md`). To run a role as an autonomous subagent during a session, instantiate it explicitly with Antigravity's runtime subagent definition tool (or attach the role file + `AGENTS.md` in a dedicated chat session).

| Role | File | Owns | Paired Skills |
| :--- | :--- | :--- | :--- |
| Principal Architect | [architect.md](./architect.md) | Technical coherence, boundaries, ADRs | `architecture-review`, `api-design` |
| Backend Engineer | [backend-engineer.md](./backend-engineer.md) | Implementation & clean modular code | `java-spring-expert`, `api-design` |
| Database Engineer | [database-engineer.md](./database-engineer.md) | Schema, indexing, locking, migrations | `database-review` |
| QA Engineer | [qa-engineer.md](./qa-engineer.md) | Independent behavioral verification | `test-engineering`, `debugging-investigator` |
| Security Engineer | [security-engineer.md](./security-engineer.md) | Threat model & security sign-off | `security-review` |
| Performance Engineer | [performance-engineer.md](./performance-engineer.md) | Profiling, benchmarks, tail latency | `performance-engineering` |
| Independent Reviewer | [independent-reviewer.md](./independent-reviewer.md) | Adversarial defect & assumption review | `code-review`, `architecture-review` |

## Typical Handover Chain

```text
Principal Architect (design + ADRs)
  ├── Database Engineer (schema + migration safety)
  ├── Security Engineer (threat model + controls)
  └── Backend Engineer (implementation + unit/integration tests)
        ├── QA Engineer (independent verification & edge cases)
        ├── Performance Engineer (baseline profiling & benchmarks, when applicable)
        └── Independent Reviewer (read-only challenge & final defect check)
```

Human Technical Lead approves scope, ADRs, risky trade-offs, releases, and all Git commits/pushes.
