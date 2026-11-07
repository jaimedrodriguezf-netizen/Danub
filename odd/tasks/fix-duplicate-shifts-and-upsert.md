# Feature: Prevent Duplicate Shifts & Enable Idempotent Upsert

## Specs
- **S1 (Supabase Upsert & Unique Constraint)**: Add `UNIQUE (date, device_info)` constraint and `updated_at` column to `public.driver_shifts`. Enable `UPDATE` RLS policy for anon. Purge older duplicates from 2026-11-07 keeping only the authoritative record.
- **S2 (Idempotent SupabaseClient Sync)**: In `SupabaseClient.kt`, use `on_conflict=date,device_info` with `resolution=merge-duplicates` so repeated syncs update rather than insert duplicate rows.
- **S3 (App Deduplication & Change Detection)**: In `MainActivity.kt`:
  1. Only send sync to Supabase if values actually changed or if it's the first registration of the day.
  2. If today's shift is already registered and user taps "Continuar" with unchanged numbers, dismiss immediately without redundant API calls.
  3. Ensure a new day starts clean rather than locking stale values.
- **S4 (Verification & Build)**: Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Supabase DDL migration: purge duplicates, add unique constraint on `(date, device_info)`, add `updated_at`, and grant anon update (S1).
- [x] Task 2: Update `SupabaseClient.kt` to use `on_conflict=date,device_info` and `resolution=merge-duplicates` (S2).
- [x] Task 3: In `MainActivity.kt`, add change-detection logic and prevent redundant syncs when values haven't changed (S3).
- [x] Task 4: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.176 (Build 177)` in `dist/danub.apk`.
- Supabase: Older duplicates deleted; constraint `driver_shifts_date_device_key` enforced; anon update policy active.
- Deduplication: Idempotent upsert via PostgREST (`resolution=merge-duplicates`); `MainActivity` skips re-sync when shift values are unchanged; fresh days start with clean inputs.

## Log
- L1: User reported: "ok pero si miras que hay registros repetidos y cuando yo ingreso los vales que puse anteriormente sigue persistente hay que evitar los duplocados"
