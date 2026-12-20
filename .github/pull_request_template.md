## Summary

<!-- What changed and why? Link related issue/spec/ADR. -->

## Type of Change

- [ ] Feature (`feat`)
- [ ] Bug fix (`fix`)
- [ ] Documentation / ADR (`docs`)
- [ ] Rules / Skills / Workflows (`.agents/`)
- [ ] Experiment / Benchmark (`exp`)
- [ ] Maintenance / CI (`chore`)

## Key Trade-Offs & Risks

<!-- Concurrency, transaction, migration, API compatibility, security, or performance trade-offs. -->

## Verification Evidence

<!-- Paste exact commands executed and observed output. Explicitly mark anything not run and why. -->

```sh
./scripts/validate-repo.sh
```

## Checklist

- [ ] Follows [AGENTS.md](../AGENTS.md) (no unverified claims, no unnecessary dependencies, no Python requirement).
- [ ] Zero secrets, `.env` files, credentials, or personal data included.
- [ ] Automated tests added/updated (regression test for bug fixes).
- [ ] Docs, API specs, or ADRs updated in sync with behavior changes.
- [ ] Independent review (`code-review` skill) completed for non-trivial changes.
