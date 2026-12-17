# Schema & RLS tests (local only)

First test layer for the Danub database before production hardening.

## What it covers

- `00_bootstrap.sql`: local auth role/schema shim and pgTAP extension setup.
- `10_prod_schema_snapshot.sql`: local snapshot of the current Danub production
  schema (core tables, constraints, indexes, policies, grants, RPCs, triggers).
  `indrive_*` and `safety_zones` are intentionally excluded.
- `01_schema_contract.sql`: table/column/PK/FK/index/function/trigger/RLS
  contract assertions. Expected GREEN on the current snapshot.
- `02_private_rls.sql`: owner A/B isolation, anon denial, idempotency,
  immutability trigger and rating update path for `driver_offers` /
  `driver_completed_trips`. Expected GREEN.
- `03_hardening_target.sql`: target hardening contract for missing constraints,
  feedback limits, owner-scoped shifts and closing legacy anon access. Expected
  RED until Phases 1-2 are applied.

## Run

```bash
bash supabase/tests/schema/run.sh
```

Requires Docker and the cached local image `public.ecr.aws/supabase/postgres:17.12.0.006`
(or set `DANUB_TEST_PG_IMAGE`). The script starts a fresh disposable
container and removes it on exit; it never connects to production.

## Notes

- First run (2026-12-17) against the snapshot:
  - `01_schema_contract.sql`: 23/23 OK.
  - `02_private_rls.sql`: 16/16 OK.
  - `03_hardening_target.sql`: 0/15 (RED baseline expected): nullable
    client_event_id/started_at/completed_at, missing natural unique key,
    missing owner_id on driver_shifts, nullable feedback status, no feedback
    length limits, and open legacy anon access on trips/completed_trips/driver_shifts.
- This is a schema/RLS suite, not an app integration suite. Storage bucket tests
  and full PostgREST/JWT tests are the next layer (Supabase local stack or
  standalone PostgREST).
- When production migrations are added, update the snapshot and move the
  corresponding `03_hardening_target.sql` assertions into passing contract
  tests.
