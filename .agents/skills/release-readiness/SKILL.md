---
name: release-readiness
description: >-
  Runs the pre-release readiness workflow: verifies tests and builds, inspects
  database migrations and configuration, checks security and observability,
  validates deployment/rollback assumptions, and produces a go/no-go checklist.
---

# Workflow: Release Readiness (`/release-readiness`)

## Activation Criteria

- **Use when:** Preparing to tag, deploy, promote, or hand over a release candidate of any project in this repository.
- **Do not use when:** Early exploration or unapproved design phases.

## Step-by-Step Procedure

1. **Confirm release scope & target.** Record exact branch/commit SHA, version, changelog summary, included migrations, and breaking-change status.
2. **Run automated checks & tests.** Execute repo validation (`./scripts/validate-repo.sh`) and full project build/test suites (`mvn verify`, frontend build/lint/test). Record exact command output; mark missing environments (e.g., Docker/Testcontainers) as explicit gaps — never assume green.
3. **Inspect database migrations.** Verify forward compatibility with the currently running app version, lock severity (`CREATE INDEX CONCURRENTLY`, `NOT VALID` constraints), checksum immutability, backfill plan, and rollback/forward-fix procedure.
4. **Inspect configuration & secrets.** Check required env vars vs. `.env.example`, fail-fast startup validation, profile defaults (`local` vs. `prod`), timeouts, pool sizes, and absence of committed secrets or debug flags.
5. **Run security checks.** Confirm no committed credentials/PII, dependency vulnerability scan status (`mvn`/npm audit if available), authn/authz defaults, CORS/actuator exposure, and safe error responses.
6. **Verify observability & operability.** Confirm health/readiness endpoints, key metrics (`throughput`, error/reject counts, `p50`/`p95`/`p99` latency), structured logs with correlation IDs, and alert/runbook coverage.
7. **Verify deployment & rollback assumptions.** Check artifact build reproducibility, startup ordering, graceful shutdown handling, backup/recovery expectations, and exact rollback steps (including why DB rollback is or isn't safe).
8. **Produce Go / No-Go Release Checklist.** Clearly mark `GO`, `GO WITH ACCEPTED RISKS`, or `NO-GO`, listing every blocker and unverified gate.

## Required Tools & Evidence

- Target commit/diff, build/test command outputs, migration SQL, config files, and security scan outputs (or explicit notice if unavailable).

## Expected Output Format

```markdown
## Release Readiness Report: <Project / Version>

**Decision:** GO | GO WITH ACCEPTED RISKS | NO-GO
**Target:** <branch / commit>

### Gate Summary
| Gate | Status (Pass / Warn / Fail / Not Run) | Evidence / Notes |
| :--- | :--- | :--- |
| Build & Tests | | |
| Migrations & Backward Compat | | |
| Config & Secrets | | |
| Security & Dependencies | | |
| Observability & Alerts | | |
| Deployment & Rollback Plan | | |

### Blockers / Required Actions Before Release
### Accepted Risks & Post-Release Verification Steps
### Exact Rollback Procedure
```

## Verification Checklist

- [ ] Every test/build gate backed by actual command output (not assumptions).
- [ ] Migrations checked for lock impact and rollback/forward-fix safety.
- [ ] Zero secrets, debug flags, or unsafe defaults in release configs.
- [ ] Unrun checks (Docker, live staging smoke test, CVE scan) explicitly flagged.
- [ ] Clear Go/No-Go recommendation and post-deploy smoke test steps included.

## Common Failure Modes

- Treating `Not Run` gates as `Pass` because code "looks clean."
- Deploying schema-dropping migrations alongside old app instances.
- Missing rollback steps or post-deploy verification signals.
