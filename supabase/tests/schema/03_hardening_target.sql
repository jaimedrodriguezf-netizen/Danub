-- Target hardening contract: these assertions are RED on the current production
-- schema and should turn GREEN as Phases 1-2 are applied.
BEGIN;
SELECT plan(16);

-- Missing constraints on private history tables.
SELECT is(
    (SELECT is_nullable FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'driver_offers' AND column_name = 'client_event_id'),
    'NO', 'driver_offers.client_event_id must be NOT NULL');
SELECT is(
    (SELECT is_nullable FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'driver_completed_trips' AND column_name = 'client_event_id'),
    'NO', 'driver_completed_trips.client_event_id must be NOT NULL');
SELECT is(
    (SELECT is_nullable FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'driver_completed_trips' AND column_name = 'started_at'),
    'NO', 'driver_completed_trips.started_at must be NOT NULL');
SELECT is(
    (SELECT is_nullable FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'driver_completed_trips' AND column_name = 'completed_at'),
    'NO', 'driver_completed_trips.completed_at must be NOT NULL');
SELECT is(
    (SELECT count(*) FROM pg_indexes
     WHERE schemaname = 'public' AND tablename = 'driver_completed_trips'
       AND indexdef ILIKE 'CREATE UNIQUE INDEX%'
       AND indexdef ILIKE '%owner_id%'
       AND indexdef ILIKE '%started_at%'
       AND indexdef ILIKE '%completed_at%'),
    1::bigint, 'natural unique index (owner_id, started_at, completed_at) exists');

-- Shifts need ownership and must not be publicly readable/writable.
SELECT has_column('public', 'driver_shifts', 'owner_id', 'driver_shifts has owner_id');
SELECT is(
    (SELECT is_nullable FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'feedback_reports' AND column_name = 'status'),
    'NO', 'feedback_reports.status must be NOT NULL default pending');

-- Feedback length limits must reject oversized anonymous inserts.
SET LOCAL ROLE anon;
SELECT throws_ok(
    $$INSERT INTO public.feedback_reports (driver_notes, ocr_raw_text)
      VALUES (repeat('x', 2001), repeat('y', 20001))$$,
    '23514', NULL, 'oversized anonymous feedback insert is rejected');
RESET ROLE;

-- Legacy anon access must be closed (or moved behind owner/auth policies).
SET LOCAL ROLE anon;
SELECT throws_ok('SELECT count(*) FROM public.trips', '42501', NULL, 'anon cannot read legacy trips');
SELECT throws_ok(
    $$INSERT INTO public.trips (raw_text, fare) VALUES ('probe', 1.0)$$,
    '42501', NULL, 'anon cannot insert legacy trips');
SELECT throws_ok('SELECT count(*) FROM public.completed_trips', '42501', NULL, 'anon cannot read legacy completed_trips');
SELECT throws_ok(
    $$INSERT INTO public.completed_trips (offer_raw_text, actual_pay) VALUES ('probe', 1.0)$$,
    '42501', NULL, 'anon cannot insert legacy completed_trips');
SELECT throws_ok('SELECT count(*) FROM public.driver_shifts', '42501', NULL, 'anon cannot read driver_shifts');
SELECT throws_ok(
    $$INSERT INTO public.driver_shifts (date, device_info) VALUES ('2026-12-17', 'probe')$$,
    '42501', NULL, 'anon cannot insert driver_shifts');
SELECT throws_ok(
    $$UPDATE public.driver_shifts SET notes = 'tampered' WHERE device_info = 'probe'$$,
    '42501', NULL, 'anon cannot update driver_shifts');
SELECT throws_ok(
    $$SELECT public.rate_completed_trip(now(), now(), 5::smallint, null, null, 'SAME')$$,
    '42501', NULL, 'anon cannot execute legacy rating RPC');
RESET ROLE;

SELECT * FROM finish();
ROLLBACK;
