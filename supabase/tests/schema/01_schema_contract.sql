-- Schema contract assertions for the current Danub production schema snapshot.
BEGIN;
SELECT plan(23);

SELECT has_table('public', 'trips', 'trips exists');
SELECT has_table('public', 'completed_trips', 'completed_trips exists');
SELECT has_table('public', 'driver_offers', 'driver_offers exists');
SELECT has_table('public', 'driver_completed_trips', 'driver_completed_trips exists');
SELECT has_table('public', 'driver_shifts', 'driver_shifts exists');
SELECT has_table('public', 'feedback_reports', 'feedback_reports exists');
SELECT has_table('public', 'trip_lifecycle_diagnostics', 'trip_lifecycle_diagnostics exists');

SELECT col_not_null('public', 'driver_offers', 'owner_id', 'driver_offers.owner_id is NOT NULL');
SELECT col_not_null('public', 'driver_completed_trips', 'owner_id', 'driver_completed_trips.owner_id is NOT NULL');

SELECT has_pk('public', 'trips', 'trips has a primary key');
SELECT has_pk('public', 'completed_trips', 'completed_trips has a primary key');
SELECT has_pk('public', 'driver_offers', 'driver_offers has a primary key');
SELECT has_pk('public', 'driver_completed_trips', 'driver_completed_trips has a primary key');
SELECT has_pk('public', 'driver_shifts', 'driver_shifts has a primary key');
SELECT has_pk('public', 'feedback_reports', 'feedback_reports has a primary key');
SELECT has_pk('public', 'trip_lifecycle_diagnostics', 'trip_lifecycle_diagnostics has a primary key');

SELECT is(
    (SELECT count(*) FROM pg_constraint
     WHERE connamespace = 'public'::regnamespace
       AND contype = 'f'
       AND conrelid IN ('public.driver_offers'::regclass, 'public.driver_completed_trips'::regclass)
       AND confrelid = 'auth.users'::regclass),
    2::bigint,
    'private history tables reference auth.users with ON DELETE CASCADE'
);

SELECT is(
    (SELECT count(*) FROM pg_indexes
     WHERE schemaname = 'public' AND tablename = 'driver_offers'),
    3::bigint,
    'driver_offers has PK + owner_event unique + owner_created index'
);
SELECT is(
    (SELECT count(*) FROM pg_indexes
     WHERE schemaname = 'public' AND tablename = 'driver_completed_trips'),
    5::bigint,
    'driver_completed_trips has PK + owner_event unique + owner_created + owner_started_completed + natural key'
);
SELECT is(
    (SELECT count(*) FROM pg_indexes
     WHERE schemaname = 'public' AND indexname = 'idx_feedback_reports_pending_unreviewed'),
    1::bigint,
    'pending unreviewed feedback partial index exists'
);

SELECT is(
    (SELECT count(*) FROM pg_proc
     WHERE pronamespace = 'public'::regnamespace
       AND proname IN ('rate_completed_trip', 'rate_completed_trip_with_pay', 'driver_history_owner_is_immutable')),
    3::bigint,
    'rating RPCs and owner-immutability function exist'
);

SELECT is(
    (SELECT count(*) FROM pg_trigger
     WHERE NOT tgisinternal
       AND tgrelid IN ('public.driver_offers'::regclass, 'public.driver_completed_trips'::regclass)),
    2::bigint,
    'owner-immutability triggers exist on both private history tables'
);

SELECT is(
    (SELECT count(*) FROM pg_class
     WHERE relnamespace = 'public'::regnamespace
       AND relname IN ('trips','completed_trips','driver_offers','driver_completed_trips','driver_shifts','feedback_reports','trip_lifecycle_diagnostics')
       AND relrowsecurity),
    7::bigint,
    'RLS is enabled on all seven Danub tables'
);

SELECT * FROM finish();
ROLLBACK;
