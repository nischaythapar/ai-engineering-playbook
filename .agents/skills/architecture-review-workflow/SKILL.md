---
name: architecture-review-workflow
description: >-
  Runs the end-to-end architecture review workflow: understand requirements, inspect
  current or proposed architecture, identify bottlenecks and risks, evaluate
  alternatives, produce prioritized findings, and draft an ADR if approved.
  Use when conducting a formal architecture review session.
---

# Workflow: Architecture Review (`/architecture-review-workflow`)

## Activation Criteria

- **Use when:** Running a formal end-to-end review of a system design, project proposal, scaling plan, or major refactor that may result in an ADR.
- **Note:** Named `architecture-review-workflow` to avoid colliding with the core [architecture-review](../architecture-review/SKILL.md) specialist skill.

## Step-by-Step Procedure

1. **Understand requirements & SLOs.** Gather functional goals, scale/throughput targets, latency percentiles (`p50`/`p95`/`p99`), consistency/durability needs, constraints, and non-goals.
2. **Inspect the architecture.** Read existing docs, ADRs, schemas, API specs, dependency manifests, and key source modules. Trace data flow and trust boundaries.
3. **Identify bottlenecks & failure modes.** Check coupling, contention points, transaction boundaries, dual writes, crash recovery, security boundaries, and operational complexity using [architecture-review](../architecture-review/SKILL.md).
4. **Evaluate alternatives.** Compare at least two viable options (always including the simplest modular-monolith/baseline approach) across correctness, performance, complexity, and cost.
5. **Write prioritized findings.** Classify findings (`Blocker`, `High`, `Medium`, `Low`) with concrete recommendations and open questions.
6. **STOP for decision approval.** Review findings and recommended option with the user/technical lead.
7. **Create ADR if approved.** Copy [adr-template.md](../../../docs/templates/adr-template.md) to the appropriate `adr/` directory with status `Accepted` (or `Proposed`), recording context, decision, alternatives, consequences, and verification plan.
8. **Update linked design docs.** Ensure `SYSTEM_DESIGN.md` / `API_SPEC.md` references the new ADR so no stale guidance remains.

## Required Tools & Evidence

- Target system docs, source layout, existing ADRs, and any measured benchmarks/plans.
- Explicit user sign-off before marking an ADR `Accepted`.

## Expected Output Format

- Structured Architecture Review report (per [architecture-review](../architecture-review/SKILL.md)) followed by (once approved) the created ADR file path and updated doc links.

## Verification Checklist

- [ ] Requirements separated from assumptions and estimates.
- [ ] At least two alternatives evaluated honestly, including simplest baseline.
- [ ] Consistency, concurrency, crash recovery, security, and observability all covered.
- [ ] Findings prioritized with actionable next steps.
- [ ] ADR created only after decision alignment, using the repository ADR template.

## Common Failure Modes

- Marking an ADR `Accepted` without explicit user sign-off.
- Reviewing diagrams without cross-checking actual code, schemas, or library guarantees.
- Proposing premature distributed systems without quantitative justification.
