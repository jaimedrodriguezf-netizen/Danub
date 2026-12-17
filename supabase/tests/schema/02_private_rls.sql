-- Private owner-scoped history RLS tests (expected to PASS on current production snapshot).
BEGIN;
SELECT plan(16);

INSERT INTO auth.users (id, email) VALUES
    ('11111111-1111-1111-1111-111111111111', 'driver-a@example.test'),
    ('22222222-2222-2222-2222-222222222222', 'driver-b@example.test')
ON CONFLICT (id) DO NOTHING;

-- Seed one row per owner as table owner (bypasses RLS for fixture setup).
INSERT INTO public.driver_offers
    (owner_id, client_event_id, "timestamp", fare, total_distance_km, total_duration_min,
     operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable)
VALUES
    ('11111111-1111-1111-1111-111111111111', 'seed-offer-a', 1700000000000, 5.00, 10.0, 30, 1.00, 4.00, 80.00, 0.40, 8.00, 'GOOD', true),
    ('22222222-2222-2222-2222-222222222222', 'seed-offer-b', 1700000000001, 6.00, 10.0, 30, 1.00, 5.00, 83.00, 0.50, 10.00, 'GREAT', true);

INSERT INTO public.driver_completed_trips
    (owner_id, client_event_id, started_at, completed_at, estimated_pay, actual_pay,
     estimated_distance_km, estimated_duration_min, actual_duration_min, profit_category, driver_verdict)
VALUES
    ('11111111-1111-1111-1111-111111111111', 'seed-trip-a', '2026-12-17T10:00:00Z', '2026-12-17T10:25:00Z', 5.00, 5.00, 10.0, 30, 25, 'GOOD', 'OK'),
    ('22222222-2222-2222-2222-222222222222', 'seed-trip-b', '2026-12-17T11:00:00Z', '2026-12-17T11:25:00Z', 6.00, 6.00, 10.0, 30, 25, 'GREAT', 'OK');

-- anon has zero privileges on private history tables.
SET LOCAL ROLE anon;
SELECT set_config('request.jwt.claim.sub', '', true);
SELECT throws_ok('SELECT count(*) FROM public.driver_offers', '42501', NULL, 'anon cannot read driver_offers');
SELECT throws_ok('SELECT count(*) FROM public.driver_completed_trips', '42501', NULL, 'anon cannot read driver_completed_trips');
SELECT throws_ok(
    'INSERT INTO public.driver_offers ("timestamp", fare, total_distance_km, total_duration_min, operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable) VALUES (1, 1, 1, 1, 1, 1, 1, 1, 1, ''GOOD'', true)',
    '42501', NULL, 'anon cannot insert driver_offers');
RESET ROLE;

-- Owner A sees and writes only own rows.
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', true);
SELECT is((SELECT count(*) FROM public.driver_offers), 1::bigint, 'owner A sees exactly own offer');
SELECT is((SELECT count(*) FROM public.driver_completed_trips), 1::bigint, 'owner A sees exactly own completed trip');
SELECT lives_ok(
    $$INSERT INTO public.driver_offers (client_event_id, "timestamp", fare, total_distance_km, total_duration_min, operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable)
      VALUES ('offer-a-new', 1700000000002, 4.00, 8.0, 20, 1.00, 3.00, 75.00, 0.375, 9.00, 'GOOD', true)$$,
    'owner A inserts own offer with server-assigned owner_id');
SELECT is((SELECT count(*) FROM public.driver_offers), 2::bigint, 'owner A now sees two own offers');
SELECT throws_ok(
    $$INSERT INTO public.driver_offers (owner_id, "timestamp", fare, total_distance_km, total_duration_min, operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable)
      VALUES ('22222222-2222-2222-2222-222222222222', 1700000000003, 4.00, 8.0, 20, 1.00, 3.00, 75.00, 0.375, 9.00, 'GOOD', true)$$,
    '42501', NULL, 'owner A cannot insert a row owned by B');
SELECT throws_ok(
    $$UPDATE public.driver_offers SET fare = 99 WHERE client_event_id = 'seed-offer-a'$$,
    '42501', NULL, 'owner A cannot update immutable offer history');
SELECT throws_ok(
    $$DELETE FROM public.driver_offers WHERE client_event_id = 'seed-offer-a'$$,
    '42501', NULL, 'owner A cannot delete offer history');
SELECT throws_ok(
    $$INSERT INTO public.driver_offers (client_event_id, "timestamp", fare, total_distance_km, total_duration_min, operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable)
      VALUES ('seed-offer-a', 1700000000004, 4.00, 8.0, 20, 1.00, 3.00, 75.00, 0.375, 9.00, 'GOOD', true)$$,
    '23505', NULL, 'duplicate (owner_id, client_event_id) is rejected');
SELECT throws_ok(
    $$UPDATE public.driver_completed_trips SET owner_id = '22222222-2222-2222-2222-222222222222' WHERE client_event_id = 'seed-trip-a'$$,
    '42501', NULL, 'owner_id is immutable on completed trips');
SELECT lives_ok(
    $$UPDATE public.driver_completed_trips SET driver_rating = 5 WHERE client_event_id = 'seed-trip-a'$$,
    'owner A can rate own completed trip');
RESET ROLE;

-- Owner B sees only B rows.
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', true);
SELECT is((SELECT count(*) FROM public.driver_offers), 1::bigint, 'owner B sees only own offer (not A rows)');
SELECT is((SELECT count(*) FROM public.driver_completed_trips), 1::bigint, 'owner B sees only own completed trip (not A rows)');
SELECT is((SELECT count(*) FROM public.driver_completed_trips WHERE driver_rating IS NOT NULL), 0::bigint, 'owner B cannot see A rating update');
RESET ROLE;

SELECT * FROM finish();
ROLLBACK;
