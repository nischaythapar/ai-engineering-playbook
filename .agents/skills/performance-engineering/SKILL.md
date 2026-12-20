---
name: performance-engineering
description: >-
  Guides evidence-based performance analysis and optimization covering profiling,
  CPU/memory/allocation analysis, throughput, p50/p95/p99 latency, load testing,
  and reproducible benchmarks (including JMH). Use when investigating slow endpoints,
  high CPU/GC/memory usage, throughput ceilings, or designing benchmark plans.
---

# Performance Engineering

## Activation Criteria

- **Use when:** Diagnosing latency spikes, throughput bottlenecks, high CPU/memory/GC overhead, designing load tests or capacity plans, or authoring JMH JVM benchmarks.
- **Do not use when:** Correctness is not yet established or a feature is still buggy (fix correctness first via `debugging-investigator` / `test-engineering`).

## Operating Procedure

1. **Define measurable goals first.** State workload shape (read/write mix, payload size, concurrency, key skew), target throughput, and latency SLOs (`p50`, `p95`, `p99`, max/tail) — never chase vague "make it faster."
2. **Verify correctness & isolate the environment.** Confirm baseline passes functional tests; record hardware (CPU cores, RAM), OS, JVM version, GC flags, DB version, pool sizes, and dataset size.
3. **Measure baseline & profile before optimizing.**
   - **CPU & wall time:** JFR, `async-profiler` (flame graphs), or sampling profilers.
   - **Memory & allocations:** JFR allocation events, GC logs (`-Xlog:gc*`), heap histograms (`jcmd <pid> GC.class_histogram`).
   - **I/O & DB:** HikariCP wait time, PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)`, lock waits, network RTT.
   - Separate queuing/coordination delay from actual service time (watch for coordinated omission in load generators).
4. **Benchmark reproducibly.**
   - For JVM hot-path code: use **JMH** with proper warmup iterations, forks, `Blackhole.consume`, realistic object graphs, and single-variable changes.
   - For end-to-end load tests: ramp up steadily, warm caches/JIT, sustain steady state, report full histograms (`p50`, `p95`, `p99`, `p99.9`), error rate, and saturation indicators (CPU, GC pause, pool utilization).
5. **Optimize the dominant bottleneck only.** Target the biggest measured contributor first (algorithm/data structure → I/O round trips/batching → lock contention → allocation/boxing → JVM flags). Document expected gain vs. complexity cost.
6. **Re-measure with identical methodology.** Compare before/after numbers across repeated runs (watch variance/noise, not cherry-picked best runs).
7. **Re-verify correctness & regressions.** Run full test suite and check tail latency/memory under sustained load (watch for cache-bloat OOMs or lock-starvation regressions).

## Required Tools & Evidence

- Target SLO/workload definition and environment specs.
- Baseline + post-change profiling artifacts (JFR, GC logs, flame graph summary, `EXPLAIN ANALYZE`, or JMH JSON/table output).
- Exact commands to reproduce the benchmark.

## Expected Output Format

```markdown
## Performance Analysis: <Component / Endpoint>

### 1. Target & Workload
- Workload, dataset size, concurrency, environment, JVM/DB config

### 2. Baseline Measurements
| Metric | Baseline | Target | Evidence Source |
| :--- | :--- | :--- | :--- |
| Throughput | | | |
| p50 / p95 / p99 Latency | | | |
| CPU / Allocation / GC | | | |

### 3. Bottleneck Analysis
- Top 1–3 proven bottlenecks with profiling evidence

### 4. Change & Trade-Offs
- Single optimization applied + maintainability/memory/consistency cost

### 5. Before vs. After Results
| Metric | Before | After | Delta | Variance / Notes |
| :--- | :--- | :--- | :--- | :--- |

### 6. Repro Commands & Next Bottleneck
```

## Verification Checklist

- [ ] Correctness verified before benchmarking.
- [ ] Profiling evidence identified the bottleneck before editing code.
- [ ] Environment, dataset size, warmup, and workload parameters recorded.
- [ ] Tail latency (`p95`, `p99`) reported — not just averages.
- [ ] Coordinated omission risk noted for closed-loop load tests.
- [ ] Before/after results measured with identical commands and checked for variance.
- [ ] Functional tests re-run after optimization.

## Common Failure Modes

- **Optimizing without profiling:** Guessing hotspots and adding complexity that doesn't move `p99`.
- **Reporting averages only:** Hiding severe tail-latency stalls caused by GC pauses, lock contention, or pool exhaustion.
- **Unreliable microbenchmarks:** Measuring un-warmed JVM code, dead-code-eliminated loops, or ignoring GC allocation rates.
- **Coordinated omission:** Letting a slow response pause the load generator, wildly underreporting `p99` latency.
- **Trading correctness for speed:** Dropping durability, bounds checks, or synchronization without an ADR.
