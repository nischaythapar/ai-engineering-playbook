---
name: bug-investigation
description: >-
  Runs the disciplined bug investigation workflow: reproduce, collect evidence,
  trace execution, form and test hypotheses, isolate root cause, implement minimal
  fix, add regression test, and verify. Use when troubleshooting defects or flakes.
---

# Workflow: Bug Investigation (`/bug-investigation`)

## Activation Criteria

- **Use when:** Investigating a confirmed or suspected bug, failing test, race condition, data inconsistency, or production/staging incident.
- **Do not use when:** Delivering a planned feature (`new-feature`).

## Step-by-Step Procedure

Apply the detailed heuristics in [debugging-investigator](../debugging-investigator/SKILL.md) across these phases:

1. **Reproduce.** Document exact steps, inputs, environment, and expected vs. actual behavior. Run the repro command directly.
2. **Collect evidence.** Capture full stack traces, logs, correlation IDs, DB rows/plans, thread dumps, and recent `git log`/`git diff`.
3. **Trace execution.** Walk the actual code path across validation, lock, transaction, and persistence boundaries.
4. **Form hypotheses.** List 2–3 ranked, falsifiable hypotheses before editing code.
5. **Test hypotheses & identify root cause.** Run targeted checks/diagnostics to refute false hypotheses and confirm the exact causal chain.
6. **Plan the minimal fix (stop for approval if risky/broad).** Explain the root cause, proposed fix, blast radius, and regression test.
7. **Add failing regression test.** Confirm the new test fails before applying the fix.
8. **Implement the minimal fix.** Fix the root cause cleanly without unrelated churn.
9. **Verify.** Re-run the regression test plus affected suites; inspect `git diff`; confirm zero leftover debug output.
10. **Record learnings.** Note whether a rule, invariant check, or monitoring alert should be added to prevent recurrence.

## Required Tools & Evidence

- Repro command and observed failure output.
- Evidence supporting the confirmed root cause.
- Test output showing fail-before-fix → pass-after-fix.

## Expected Output Format

Use the `Investigation Report` format from [debugging-investigator](../debugging-investigator/SKILL.md), concluding with modified files, exact verification commands/results, and prevention notes.

## Verification Checklist

- [ ] Root cause proven by evidence (not assumed).
- [ ] Refuted hypotheses documented explicitly.
- [ ] Regression test verified to fail before the fix and pass after.
- [ ] Minimal diff with no silenced exceptions or unrelated refactoring.
- [ ] Sibling code paths checked for the same defect class.

## Common Failure Modes

- Editing code before reproducing or proving the root cause.
- Masking bugs with defensive null checks or swallowed exceptions.
- Skipping the regression test after making a "quick one-line fix."
