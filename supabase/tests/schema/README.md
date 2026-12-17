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
  feedback limits, owner-scoped shifts, legacy rating-RPC revocation and closing
  legacy anon access. Restored to GREEN locally by
  `20261217090000_db_hardening_v1.sql`, which is applied by the runner after the
  pre-hardening snapshot.

## Run

```bash
bash supabase/tests/schema/run.sh
```

Requires Docker and the cached local image `public.ecr.aws/supabase/postgres:17.12.0.006`
(or set `DANUB_TEST_PG_IMAGE`). The script starts a fresh disposable
container and removes it on exit; it never connects to production.

## Notes

- First run (2026-12-17) against the pre-hardening snapshot: 01 and 02 GREEN,
  03 RED (15 findings). The same command now applies the pending local hardening
  migration before the tests and all three files are expected GREEN.
- This is a schema/RLS suite, not an app integration suite. Storage bucket tests
  and full PostgREST/JWT tests are the next layer (Supabase local stack or
  standalone PostgREST).
- When production migrations are added, update the snapshot and move the
  corresponding `03_hardening_target.sql` assertions into passing contract
  tests.
