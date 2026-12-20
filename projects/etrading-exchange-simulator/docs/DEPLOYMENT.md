# Production Deployment Feasibility & Architecture — eTrading Exchange Simulator

> **Status:** `Proposed` — **Awaiting user approval before provisioning infrastructure or deploying publicly.**  
> **Scope:** Educational simulator only. Fictional instruments (`ACME`, `NOVA`, `KITE`), synthetic data, no real brokers, exchanges, customer accounts, or real market infrastructure.  
> **Target Budget:** Genuine **zero-paid-subscription** budget. No paid resources may be provisioned without explicit approval.

---

## 0. Current Deployment Prerequisites (Honest Blockers)

Before any public deployment can succeed, the following codebase gates must be cleared:

1. **Milestone 5 (REST API: `ET-401`–`ET-404`) is not yet implemented.** Spring Boot currently has `domain`, `engine`, `persistence`, and `service`, plus the React frontend (`frontend/`), but no `@RestController` endpoints serving `/v1/*`.
2. **Live PostgreSQL verification (`ET-005`, `ET-301`–`ET-307`) is blocked locally** because the OrbStack Docker daemon is not running; Flyway `V1`–`V3` and `PersistenceAndRecoveryIT` have not yet executed against PostgreSQL 16.
3. **Pre-deployment authentication gate (`X-Trader-Id`):** v1 uses a simulated `X-Trader-Id` header (no real login or JWT). See [§3 Security & Operational Readiness](#3-security-and-operational-readiness) for the mandatory protection strategy before exposing the app to the public internet.
4. **Milestone 7 (`ET-601` Prometheus metrics) & Milestone 8 (`ET-701`–`ET-702` audit/release readiness)** remain in `BACKLOG`.

---

## 1. Phase 1 — Deployment Feasibility (Oracle Cloud Always Free)

Verified via web research on **2026-12-20** against Oracle Cloud Free Tier documentation and community reports.

### 1.1 Verified Resource Limits

| Resource | Oracle Cloud Always Free Limit | Notes & Restrictions |
| :--- | :--- | :--- |
| **Ampere A1 Compute (ARM64)** | **2 OCPUs total**, **12 GB RAM total** (`1,500` OCPU-hrs / `9,000` GB-hrs per month) | Halved from the older 4 OCPU / 24 GB allowance. Flexible as 1 VM (2 OCPU / 12 GB) or 2 VMs (1 OCPU / 6 GB each). Must be created in tenancy's **home region**. |
| **AMD Micro Compute (`x86_64`)** | 2 × `VM.Standard.E2.1.Micro` (1/8 OCPU, 1 GB RAM each) | **Too tight** for JVM (Spring Boot) + PostgreSQL 16 + Caddy on a single node without heavy swap. |
| **Block & Boot Storage** | **200 GB total** Always Free | Default boot volume uses ~47–50 GB, leaving ~150 GB for PostgreSQL data/backups. Up to 5 free volume backups. |
| **Object Storage** | **20 GB** Standard/Infrequent/Archive | 50,000 GET/PUT requests/month; suitable for off-VM encrypted PostgreSQL backup archives. |
| **Public IPv4** | 2 ephemeral public IPv4 addresses | Reserved IPv4 is paid only if left unattached; verify "Always Free-eligible" tag. |
| **Outbound Egress** | **10 TB / month** | Vastly exceeds educational simulator traffic. |
| **Expiry** | No expiry for Always Free resources | 30-day free trial credits expire, but Always Free resources remain free indefinitely. |

### 1.2 Sources

- [Oracle Cloud Free Tier](https://www.oracle.com/cloud/free/) (official Always Free specification)
- InfoQ, fastero.com, and terminalbytes.com reporting the updated 2 OCPU / 12 GB Ampere A1 Always Free allocation, card verification hold, capacity limits, and idle reclamation policy.

### 1.3 Eligibility, Cost Traps & Operational Risks

| Risk | Details | Mitigation |
| :--- | :--- | :--- |
| **Identity verification card** | Valid credit/debit card required at signup (~$1 temporary authorization hold dropped in 3–7 business days). Prepaid and single-use virtual cards are often rejected. | Use a standard card; **do not** upgrade to Pay-As-You-Go (PAYG) unless accepting billing risk. |
| **Accidental paid resources** | Volumes > 200 GB total, extra load balancers, or non-Always-Free shapes incur charges if on PAYG. | Always confirm the **`Always Free-eligible`** badge during provisioning and stay on the Free tier tenancy. |
| **"Out of Host Capacity"** | Ampere A1 ARM shapes frequently hit host capacity limits in popular regions. | Choose a home region carefully, retry across Availability Domains (ADs), or automate retry (do **not** spin up paid shapes). |
| **Idle Instance Reclamation** | Oracle may reclaim (stop/delete) Always Free instances if **all** of 95th-percentile CPU, network, and (for A1 ARM) memory utilization stay **below 20% over a rolling 7-day window**. | Keep realistic PostgreSQL backups/health monitoring and back up data off-VM to Object Storage; understand a quiet demo VM can still be reclaimed. |
| **Account inactivity** | Free accounts inactive for 30+ days may be suspended/terminated. | Keep periodic verified backups and documented re-provisioning steps (Compose + `.env` + DB restore). |
| **ARM64 image compatibility** | Ampere A1 is `linux/arm64`. | All Docker images (`caddy:2-alpine`, `eclipse-temurin:21-jre-alpine`, `postgres:16-alpine`, `node:20-alpine` build stage) natively publish `linux/arm64` manifests. |

### 1.4 Feasibility Verdict

**Oracle Cloud Always Free Ampere A1 (1 VM, 2 OCPU / 12 GB RAM, 50 GB boot + optional 20–50 GB data block volume, Ubuntu 24.04 LTS ARM64)** is **feasible and strongly preferred** for this simulator:
- Runs Caddy + React static bundle + Spring Boot Java 21 + PostgreSQL 16 comfortably with generous headroom and zero sleeping/pausing.
- Does not require any paid subscription.
- Fallback options (Render, Fly.io, Railway free tiers) either sleep/pause on idle or lack persistent zero-cost PostgreSQL without expiry, so they are **not** recommended unless OCI host capacity cannot be obtained in the user's home region.

---

## 2. Phase 2 — Production Architecture (Docker Compose)

### 2.1 Network Topology

```text
Internet
   │
   │  TCP 80 (HTTP -> HTTPS redirect) & TCP 443 (HTTPS + HTTP/3)
   ▼
┌────────────────────────────────────────────────────────────────┐
│  Oracle Cloud VM (Ubuntu 24.04 ARM64, Always Free)             │
│  UFW / OCI Security List: ONLY 22 (SSH restricted), 80, 443    │
│                                                                │
│  ┌──────────────────────┐                                      │
│  │  caddy               │  edge_net (public 80/443)            │
│  │  - Automatic HTTPS   │  + app_net (internal)                │
│  │  - Static React dist │                                      │
│  │  - /v1/* proxy       │                                      │
│  │  - Optional basicauth│                                      │
│  └──────────┬───────────┘                                      │
│             │ http://backend:8080  (private app_net only)      │
│  ┌──────────▼───────────┐                                      │
│  │  backend             │  app_net (internal, NO host ports)   │
│  │  - Spring Boot 3.3.5 │                                      │
│  │  - Java 21 non-root  │                                      │
│  │  - Flyway V1..V3     │                                      │
│  └──────────┬───────────┘                                      │
│             │ postgres:5432  (private db_net only)             │
│  ┌──────────▼───────────┐                                      │
│  │  postgres            │  db_net (internal, NO host ports)    │
│  │  - PostgreSQL 16     │                                      │
│  │  - Persistent volume │  ◄── /var/lib/postgresql/data        │
│  └──────────────────────┘                                      │
└────────────────────────────────────────────────────────────────┘
```

### 2.2 Container Design & Resource Limits

Sized conservatively for a **2 OCPU / 12 GB RAM** VM (leaves headroom for OS, page cache, `pg_dump`, and container restarts). Also notes a smaller **1 OCPU / 6 GB** fallback if only 1 OCPU can be provisioned.

| Service | Base Image (`linux/arm64`) | Networks | Exposed Host Ports | User | Memory Limit (12 GB VM / 6 GB fallback) | Restart Policy | Health Check |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`caddy`** | `caddy:2-alpine` (with React `dist/` copied from `node:20-alpine` build stage) | `edge_net`, `app_net` | `80:80`, `443:443`, `443:443/udp` | non-root `caddy` (or `NET_BIND_SERVICE`) | `256 MB` / `192 MB` | `unless-stopped` | `wget -q --spider http://127.0.0.1:2019/config/ \|\| exit 1` |
| **`backend`** | `eclipse-temurin:21-jre-alpine` (multi-stage build from `maven:3.9-eclipse-temurin-21`) | `app_net`, `db_net` | **None** | non-root `appuser` (UID 10001) | `2 GB` (`-Xms512m -Xmx1g`) / `1.25 GB` (`-Xmx768m`) | `unless-stopped` | `wget -qO- http://127.0.0.1:8080/actuator/health/readiness` |
| **`postgres`** | `postgres:16-alpine` | `db_net` | **None** | `postgres` (default non-root) | `2 GB` / `1 GB` | `unless-stopped` | `pg_isready -U ${POSTGRES_USER} -d ${POSTGRES_DB}` |

### 2.3 Key Configuration Details

- **Separate networks:** `edge_net` (public ingress), `app_net` (`internal: true` — Caddy ↔ Backend), `db_net` (`internal: true` — Backend ↔ PostgreSQL). Caddy cannot reach PostgreSQL directly; the internet cannot reach Backend or PostgreSQL.
- **Persistent volumes:**
  - `etrading_pgdata` → `/var/lib/postgresql/data` (survives container restarts and image upgrades).
  - `caddy_data` → `/data` (TLS certificates & ACME account state).
  - `caddy_config` → `/config`.
- **Automatic HTTPS:** Caddy provisions Let's Encrypt TLS certificates automatically when a DNS `A` record points to the VM's public IPv4 (free options: a subdomain you own, DuckDNS, or `nip.io`/sslip.io for temporary smoke tests).
- **Environment variables:** Configured exclusively via a server-side `.env.prod` (never committed; `chmod 600 .env.prod`). The repository will contain only `.env.prod.example` with placeholder values.
- **Spring Boot runtime settings** (aligned with `src/main/resources/application.yml`):
  - `SPRING_PROFILES_ACTIVE=prod` (JSON structured logs via `logback-spring.xml`, zero stacktraces/messages in error bodies).
  - `POSTGRES_HOST=postgres`, `POSTGRES_PORT=5432`, `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`.
  - `DB_POOL_MAX_SIZE=16`, `DB_POOL_MIN_IDLE=4`.
  - `management.endpoints.web.exposure.include=health,info,metrics` (with `show-details: never` — **not** exposed publicly through Caddy; see §3).
- **Logging:** Docker `json-file` driver with `max-size: "10m"` and `max-file: "5"` on every service to prevent disk exhaustion.

---

## 3. Phase 3 — Security & Operational Readiness

| Control | Requirement | Status / Action Needed |
| :--- | :--- | :--- |
| **No default credentials** | Strong random `POSTGRES_PASSWORD` (≥ 32 chars from `openssl rand -base64 32`); no default fallback in `compose.prod.yml` (`${POSTGRES_PASSWORD:?required}`). | To enforce in `compose.prod.yml` |
| **No unauthenticated admin / actuator** | Block `/actuator/*` at Caddy (return `404` externally) or allow only `/actuator/health` without details (`show-details: never`). Never expose `/actuator/env`, `/actuator/beans`, or `/actuator/prometheus` publicly. | `application.yml` already sets `show-details: never` and omits `env`/`beans`; Caddy must block `/actuator/*`. |
| **Simulated auth (`X-Trader-Id`)** | **PRE-DEPLOYMENT BLOCKER:** v1 uses a client-supplied `X-Trader-Id` header with no real authentication. If exposed publicly without protection, any visitor can impersonate any trader ID or spam orders. | **Required before public launch:** Put **Caddy `basic_auth`** (bcrypt hash stored in `.env.prod`, never in Git) in front of the app for private demo use, **OR** obtain explicit risk acceptance with strict rate limiting + clear "Educational Demo — Simulated Traders Only" banner. |
| **CORS & Security Headers** | Same-origin deployment via Caddy eliminates cross-origin CORS requirements. Set `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, and a strict `Content-Security-Policy`. | To configure in `Caddyfile` |
| **Firewall / Ports** | OCI Security List + host `ufw` allow **only** TCP `80`, TCP `443` (and UDP `443` for HTTP/3), and TCP `22` restricted to the operator's IP with SSH key auth only (`PasswordAuthentication no`). Ports `5432` and `8080` must never be published. | To apply during Phase 6 provisioning |
| **Error Responses** | `server.error.include-stacktrace: never` and `include-message: never` already set in `application.yml`. | Verified in repo |
| **No dev credentials / real data** | Fictional instruments only (`ACME`, `NOVA`, `KITE`). Confirm `application-local.yml` is never active in prod (`SPRING_PROFILES_ACTIVE=prod`). | To verify in Phase 6 smoke test |
| **Rate Limiting & Abuse** | Limit request body size (`request_body { max_size 64KB }`) in Caddy and enforce pagination caps (`max-book-depth: 50`, `max-trade-page-size: 200`) in backend. | Backend caps configured in `application.yml`; Caddy body cap to add |

---

## 4. Phase 4 — Backup & Recovery Plan

> **Important:** Backups are **NOT** yet operational or verified. Do not claim backup readiness until an automated dump AND a restore test into a clean PostgreSQL 16 database have actually succeeded.

### 4.1 Automated PostgreSQL Backup Design

- **Tool:** `pg_dump --format=custom --no-owner --no-acl` executed inside the `postgres` container via `scripts/backup-postgres.sh` (POSIX shell, no Python).
- **Schedule:** Host `systemd` timer or `cron` running daily at `02:30 UTC` (plus a mandatory pre-deploy backup before every upgrade).
- **Storage & Encryption:**
  - Local directory `/var/backups/etrading/` (`chmod 700`), checksum file (`.sha256`) alongside every `.dump`.
  - Recommended off-VM copy: OCI Always Free Object Storage (20 GB) via OCI CLI or `rclone` with server-side encryption / `age` client-side encryption (protects against VM disk loss or idle reclamation).
- **Retention Policy:**
  - Keep **7 daily** backups locally.
  - Keep **4 weekly** backups off-VM (Sunday runs).
  - Prune older files automatically after verifying the newest backup file is non-empty and passes `pg_restore --list`.

### 4.2 Restore Procedure

1. Stop `backend` container so no writes occur during restore: `docker compose -f compose.prod.yml stop backend`.
2. Verify checksum: `sha256sum -c <backup>.dump.sha256`.
3. Create/reset target database (or restore into a fresh test DB first to verify!).
4. Restore: `docker compose -f compose.prod.yml exec -T postgres pg_restore --clean --if-exists -U "$POSTGRES_USER" -d "$POSTGRES_DB" < <backup>.dump`.
5. Start `backend`: `docker compose -f compose.prod.yml up -d backend`.
6. Verify `/actuator/health/readiness` returns `UP`, then check row counts across `instruments`, `orders`, `executions`, and `order_events`, and confirm the recovered order book matches persisted open orders.

### 4.3 Non-Production Restore Verification Plan (Required Before Marking DONE)

1. Seed synthetic orders/fills in a disposable test PostgreSQL 16 instance.
2. Run `backup-postgres.sh` and verify `.dump` + `.sha256`.
3. Drop/recreate a **separate** empty PostgreSQL 16 instance, run restore procedure, boot the app against it, and verify:
   - Exact order, execution, and event counts match.
   - `instruments.last_engine_seq` matches.
   - Recovered order book snapshot matches pre-backup state with zero duplicate executions.

---

## 5. Phase 5 — Deployment Automation & Rollback Plan

Files to create **only after user approval** of this plan:

| File | Purpose |
| :--- | :--- |
| `projects/etrading-exchange-simulator/Dockerfile.backend` | Multi-stage Maven (`maven:3.9-eclipse-temurin-21`) → slim non-root JRE (`eclipse-temurin:21-jre-alpine`, UID 10001). |
| `projects/etrading-exchange-simulator/Dockerfile.frontend` | Multi-stage Vite build (`node:20-alpine`) → Caddy (`caddy:2-alpine`) serving static `dist/` with `Caddyfile`. |
| `projects/etrading-exchange-simulator/compose.prod.yml` | Production Compose stack (`caddy`, `backend`, `postgres`) with isolated networks, limits, healthchecks, log rotation, and named volumes. |
| `projects/etrading-exchange-simulator/Caddyfile` | Auto-HTTPS, static SPA serving, `/v1/*` reverse proxy, `/actuator/*` block, security headers, body size cap, optional `basic_auth`. |
| `projects/etrading-exchange-simulator/.env.prod.example` | Placeholder template (`DOMAIN`, `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `BASIC_AUTH_USER`, `BASIC_AUTH_HASH`). Never commit real `.env.prod`. |
| `projects/etrading-exchange-simulator/scripts/backup-postgres.sh` | POSIX shell backup + checksum + retention script (safe to run via cron/systemd). |
| `.github/workflows/etrading-ci.yml` | Already exists for build/test; extend after M5/M6 approval to verify Docker image builds (`docker build` for `amd64`/`arm64`) **without** pushing secrets into Git. |

### 5.1 Safe Deployment & Rollback

- **Deploy:** Pull target git commit/image tag → take pre-deploy `pg_dump` → `docker compose -f compose.prod.yml build --pull` → `up -d` → wait for backend `readiness` healthcheck → run smoke test (instrument list, submit/match/cancel synthetic order, verify persistence).
- **Rollback:**
  - App-only regression (no schema change): tag previous images as `:prev` before deploy → re-tag & `up -d backend caddy`.
  - Schema/data migration issue: Flyway migrations are append-only (`V1`–`V3` immutable); stop `backend`, restore pre-deploy `pg_dump`, and start previous `:prev` image.
- **CI/CD secrets:** None stored in Git. If automated SSH deploy is later approved, configure GitHub Environment secrets (`OCI_HOST`, `OCI_USER`, `OCI_SSH_PRIVATE_KEY`) with manual approval gate — **do not set up yet**.

---

## 6. Next Steps Requiring User Approval

Please confirm before we proceed:

1. **Infrastructure choice:** Approve **Oracle Cloud Always Free Ampere A1** (2 OCPU / 12 GB RAM, or 1 OCPU / 6 GB fallback) in your home region.
2. **Public access protection:** Choose **Caddy Basic Auth** (recommended for a zero-auth v1 simulator) **or** public access with rate limiting and an educational demo disclaimer.
3. **Domain name:** Provide the domain/subdomain you plan to point at the VM (e.g., DuckDNS or custom domain) for automatic HTTPS.
4. **Build sequence before Phase 6:** Approve implementing **Milestone 5 (REST API: `ET-401`–`ET-404`)** and starting **OrbStack** so live PostgreSQL tests (`ET-005`, `M4`) pass before generating the production deployment files and provisioning the VM.
