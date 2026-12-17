# Feature: Database hardening v1 and app cutover

- Objective: Prepare a hardened v1 database schema, prove it locally with pgTAP/RLS, and cut the v1 app over to private tables so the production migration can be applied safely before Danub 2.
- Branch: `main` (local commits; release tag `v1.0.227-test.1`)
- Test runner: `./gradlew testDebugUnitTest` and `bash supabase/tests/schema/run.sh`

## Specs

- S1: Local-only schema/RLS suite must reproduce the current production schema, prove private owner isolation, and fail on known hardening gaps before the migration.
- S2: `20261217090000_db_hardening_v1.sql` must add private-history constraints, feedback limits, owner-scoped shifts, legacy table revocation and storage/diagnostics hardening, turning all local target tests green without touching production.
- S3: v1 app must stop using legacy `completed_trips`/`trips`/`driver_shifts`/legacy rating RPCs for new operations; signed-in drivers use `driver_offers`, `driver_completed_trips` and the owner-scoped `driver_shifts`; signed-out analytics/shift cloud sync degrade explicitly and locally.

## Tasks

- [x] T1 Local pgTAP/RLS harness and production schema snapshot (`supabase/tests/schema/`).
- [x] T2 Local hardening migration making target suite green (16/16).
- [x] T3 App v1 cutover: authenticated shift upsert, private-only completions/ratings/analytics fallback removal.
- [x] T4 Full unit suite + schema suite before publishing v1.0.227.

## Log

- L1 (user): "Ok Pero antes que nada tenemos que testear muy bien y el esquema de la base de datos todo lo que conlleva..." → local test suite first, production untouched.
- L2: initial run 01=23/23 OK, 02=16/16 OK, 03=0/15 red baseline.
- L3: local migration added; 03 turned green; legacy tables service-role-only; shift table owner-scoped.
- L4: app cutover implemented (private shift authenticated upsert, legacy completion/rating writes removed, signed-out analytics prompts sign-in). Tests: 594 unit tests OK; schema suite all green (16/16 target).
- L5: Production migration NOT applied yet; publish v1.0.227 first and install it before applying.
