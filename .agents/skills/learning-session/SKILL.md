---
name: learning-session
description: >-
  Runs an interactive engineering learning session: explains an implementation or
  design, compares alternatives and trade-offs, walks through failure scenarios,
  quizzes the developer on key concepts, and identifies areas for deeper study.
  Use when mastering a topic, subsystem, or AI-generated implementation.
---

# Workflow: Learning Session (`/learning-session`)

## Activation Criteria

- **Use when:** You want to deeply understand code you or an AI agent wrote, study an architectural concept (e.g., price-time priority, PostgreSQL MVCC, Spring proxy behavior, JMH), or prepare for senior/principal-level design discussions.
- **Goal:** Ensure the engineer retains full technical ownership and mental models — never blindly shipping AI-generated code.

## Step-by-Step Procedure

1. **Scope the session.** Anchor on one concrete artifact (a class, module, SQL plan, ADR, PR diff, or design doc) and confirm the engineer's target depth.
2. **Explain the implementation clearly.** Walk through data structures, invariants, execution flow, thread/transaction boundaries, and why each key line/decision exists — reference exact files/lines.
3. **Explain alternatives & trade-offs.** Present 2–3 realistic alternatives that could have been chosen (e.g., lock-based vs. single-writer, optimistic vs. pessimistic locking, normalized vs. denormalized) and when each wins or loses.
4. **Walk through failure scenarios.** Trace 3–5 concrete failure modes (crash mid-write, duplicate request, race condition, clock jump, DB timeout, GC pause, poison message) and show how the current design behaves or breaks.
5. **Quiz the engineer (before revealing answers).** Ask 3–5 targeted reasoning questions (predict-the-output, spot-the-bug, design-under-constraint, trade-off defense). Wait for the user's answers before grading and explaining.
6. **Evaluate answers & identify study gaps.** Give direct, constructive feedback on misconceptions and pinpoint 2–4 concrete concepts, experiments, or docs to study next.
7. **Offer optional note capture.** When useful, summarize key takeaways for `docs/learning/` (only write files when asked).

## Required Tools & Evidence

- The actual source file, diff, ADR, query plan, or design doc being studied.

## Expected Output Format

```markdown
## Learning Session: <Topic / File>

### 1. Mental Model & Execution Walkthrough
### 2. Alternatives & Trade-Off Matrix
### 3. Failure Scenarios ("How Does This Break?")
### 4. Check Your Understanding (Answer Before Peeking)
1. ...
2. ...
3. ...
```

*(After user replies: feedback per question, misconception corrections, and prioritized deeper-study list.)*

## Verification Checklist

- [ ] Grounded in actual code/specs/facts (no hand-waving or invented internals).
- [ ] Alternatives include concrete conditions under which the other option wins.
- [ ] Failure scenarios are realistic and specific to the stack (JVM/Spring/PostgreSQL/trading).
- [ ] Quiz questions test reasoning and invariants — not trivial trivia recall.
- [ ] Answers are withheld until the engineer responds.

## Common Failure Modes

- Dumping a textbook wall of text unrelated to the actual code or requirement.
- Giving away quiz answers in the same message as the questions.
- Praising vague answers instead of probing weak spots in concurrency, transactions, or invariants.
