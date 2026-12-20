# ADR-0014: Legacy Identity Quarantine and Explicit Admin Provisioning

- **Status:** Accepted
- **Date:** 2026-12-20
- **Decision Drivers:** Zero silent privilege escalation, zero accidental cross-organisation visibility, preservation of historical `V1`–`V6` orders, deterministic auditable migration.

## Context

Read-only inspection of the live PostgreSQL database revealed:
- `app_users`: `ops-admin` (`ADMIN`, `trader_id = NULL`), `ops-trader` (`TRADER`, `trader_id = demo-trader-1`).
- `orders` (91 total): `demo-trader-1` (`47`), **`trader-alpha` (`42` — no `app_users` row)**, **`trader-beta` (`2` — no `app_users` row)**.

Automatically guessing organisation membership from usernames (`ops-admin` → `Meridian Core Exchange`, `ops-trader` → `Northstar`) inside Flyway would silently rewrite ownership semantics and leave orphaned orders ambiguous.

## Decision

1. **No automatic user or order mapping in Flyway:**
   - Seed the 4 fictional institutional organisations (`ORG-AM-NORTH`, `ORG-AM-CREST`, `ORG-BD-APEX`, `ORG-EX-CORE`) **plus** a quarantine organisation **`ORG-LEGACY-UNASSIGNED`** (non-trading, zero broker relationships, zero entitlements).
   - Keep `app_users.org_id` and `app_users.desk_id` nullable for pre-existing rows during migration; require non-null `org_id` for all newly created institutional accounts.
   - **Never** rewrite historical `orders.trader_id` values or attach `trader-alpha` / `trader-beta` to any institutional organisation.
2. **Quarantine & access rules:**
   - Unmapped legacy accounts carry zero institutional trading privileges and cannot access `/v1/oms/**` or `/v1/broker/**`.
   - New institutional users cannot see quarantined legacy orders.
   - Existing legacy `/v1/orders` continues scoping strictly by `principal.traderId()`.
3. **Explicit, audited provisioning:**
   - Provide an admin-only provisioning action to explicitly assign a legacy user to an organisation/desk (recording actor, target, prior org, new org, correlation ID, and timestamp in `auth_audit_events` / institutional audit log).
   - Migrations are deterministic and idempotent; incomplete provisioning leaves accounts safely quarantined rather than granting partial privileges.

## Consequences

- **Positive:** Eliminates accidental data exposure and silent privilege escalation; preserves 100% of historical `V1`–`V6` rows and auditability.
- **Negative:** Requires one explicit operator step after `V7` to assign existing local demo users (or create fresh institutional accounts).
