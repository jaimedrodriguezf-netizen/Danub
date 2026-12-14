# Driver-owned history RLS checks (draft)

Verification for `supabase/migrations/20261204093000_driver_owned_history.sql`
(spec S3-S5). These checks are **not** a production rollout.

## What is covered

- New tables `public.driver_offers` and `public.driver_completed_trips` exist
  with RLS enabled.
- `owner_id` is `NOT NULL DEFAULT auth.uid()` on both tables.
- `anon` has zero table privileges and zero policies on the new tables, so
  unauthenticated reads and writes fail.
- `authenticated` has `SELECT` + `INSERT` only; `UPDATE` and `DELETE` fail.
- Owner A can insert/read its own rows; owner B cannot see A's rows, and B can
  insert/read only its own rows.
- Inserting a row with someone else's `owner_id` is rejected by RLS.
- Reassigning `owner_id` is rejected by the immutability trigger, even for the
  table owner.
- Duplicate `(owner_id, client_event_id)` retries are rejected.
- Legacy `public.trips` / `public.completed_trips` keep their public
  read/insert behavior, keep their rows, and receive no triggers or rules from
  this migration.
- The new private tables start empty (zero backfill); new writes do not appear
  in legacy public history.

## Local requirements

- PostgreSQL server + `psql` >= 10 (uses `:ERROR` / `\if`).
- An empty throwaway database, connected as a local superuser.
- Not available in this workspace at draft time: no PostgreSQL/`psql` and no
  Docker were installed, so these commands were **not executed** here.

## Commands

```bash
createdb danub_driver_history_test
DRIVER_HISTORY_TEST_DATABASE_URL="postgresql:///danub_driver_history_test" \
    bash supabase/tests/driver_history/run.sh
dropdb danub_driver_history_test
```

The scripts refuse to run when production-like tables already exist. Never run
`00_local_bootstrap.sql` against a real Supabase database: it replaces
`auth.uid()` with a local shim.

## Cutover notes (separate from this draft)

- Legacy policies are intentionally unchanged. Old APKs keep working against
  `public.trips` / `public.completed_trips`; their rows remain public.
- No legacy row is attributed to any driver. Once the client cutover lands,
  each account exports only rows written to the new tables from that point
  forward; existing local/legacy Excel history is preserved separately.
- The client must send authenticated writes only to the new tables (no
  double-write to legacy endpoints). That cutover, production policy changes
  for legacy data, and any cleanup remain out of scope here.
