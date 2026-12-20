---
name: security-review
description: >-
  Performs threat modeling and security reviews covering authentication, authorization,
  input validation, injection, secrets, dependency vulnerabilities, logging risks,
  and secure defaults. Use when reviewing auth changes, public APIs, file uploads,
  persistence layers, configs, dependencies, or pre-release readiness.
---

# Security Review

## Activation Criteria

- **Use when:** Threat modeling a new system/project, reviewing API/auth/config/dependency changes, handling untrusted inputs or file imports, auditing logs/errors, or preparing a release.
- **Do not use when:** Reviewing purely stylistic naming or non-security micro-optimizations.

## Operating Procedure

1. **Build a quick threat model.** Identify assets (data, state integrity, availability, credentials), trust boundaries, actors (anonymous, authenticated user, admin, external system), and entry points.
2. **Audit authentication & authorization.**
   - Check deny-by-default rules on every route/method.
   - Verify resource ownership checks on read/update/cancel endpoints (prevent IDOR / BOLA).
   - Check token/session validation (signature, issuer, audience, expiry, revocation, secure cookie flags).
   - Never trust client-supplied user IDs, roles, prices, or statuses.
3. **Audit input validation & injection surfaces.**
   - Check SQL/JPQL (parameterized queries only; watch dynamic `ORDER BY`/column names), OS command execution, template/expression injection (SpEL), path traversal, SSRF, XXE, and unsafe deserialization.
   - Enforce allowlist validation, length/quantity bounds, and request body size limits.
4. **Check secrets, crypto & sensitive data.**
   - Scan diffs/configs for hardcoded keys, passwords, tokens, connection strings, `.env` files, or real PII.
   - Verify passwords use modern adaptive hashing (Argon2/bcrypt), tokens use CSPRNG, and TLS/encryption defaults are strong.
5. **Check dependency & supply-chain risks.**
   - Flag unnecessary dependencies, unpinned versions, abandoned libraries, and known CVEs (run dependency audit tools when available; explicitly report if offline/unavailable).
6. **Check logging, error handling & audit trail.**
   - Ensure secrets, auth headers, tokens, and PII are excluded from logs and error bodies.
   - Verify security-relevant events (auth failures, rejected orders, privilege changes, cancellations) are auditable without leaking sensitive payloads.
7. **Check secure defaults & abuse resistance.**
   - Check CORS allowlists, CSRF stance (for cookie auth), security headers, rate limiting/throttling, pagination max limits (prevent DoS via `size=1000000`), and fail-closed startup config.
   - For AI/agent integrations: verify prompt-injection boundaries (untrusted data never becomes tool commands) and minimal tool permissions.
8. **Report prioritized findings with concrete remediation.** Classify `Critical`, `High`, `Medium`, `Low`, or `Informational`, including exploit scenario and fix.

## Required Tools & Evidence

- Relevant source files, security configs, API specs, dependency manifests (`pom.xml`, `package.json`), Docker/env templates, and diffs.
- Static/secret scan or dependency audit output where executed (never invent CVE scan results).

## Expected Output Format

```markdown
## Security Review: <Target>

### 1. Scope, Assets & Trust Boundaries
### 2. Findings
| Severity | Category | Location | Attack Scenario / Impact | Remediation |
| :--- | :--- | :--- | :--- | :--- |

### 3. Secure Defaults & Threat Coverage Check
- Authn/Authz, Validation/Injection, Secrets/PII, Dependencies, Logging/Audit, DoS/Limits

### 4. Residual Risks & Unverified Checks
```

## Verification Checklist

- [ ] Every externally reachable endpoint has explicit authn/authz rules (or documented educational/local-only scope).
- [ ] All SQL/JPQL/shell/template paths reviewed for injection.
- [ ] IDOR, mass assignment, and excessive request/page sizes checked.
- [ ] Zero secrets, tokens, or personal data in code, logs, fixtures, or error messages.
- [ ] Dependency/CVE audit status honestly reported (run vs. not run).
- [ ] Findings include concrete exploit scenarios and actionable fixes — not generic checklists.

## Common Failure Modes

- **Checking only the happy path:** Missing unauthenticated access to `/actuator/*`, debug endpoints, or alternate HTTP verbs.
- **Trusting client-provided prices/IDs/owners:** Letting request bodies override server-side identity or authoritative state.
- **Logging full request bodies** on error paths, accidentally capturing credentials or PII.
- **Claiming "no vulnerabilities"** without running a dependency scan or inspecting all trust boundaries.
