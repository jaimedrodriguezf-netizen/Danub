-- Post-migration assertions for the driver-owned private history draft.
--
-- Run order (see run.sh):
--   psql -f 00_local_bootstrap.sql
--   psql -f 10_legacy_fixture.sql
--   psql -f supabase/migrations/20261204093000_driver_owned_history.sql
--   psql -f 90_assert_after_migration.sql
--
-- Requires psql >= 10 (uses :ERROR / \if). Identities:
--   A = 11111111-1111-1111-1111-111111111111
--   B = 22222222-2222-2222-2222-222222222222
--   anon = unauthenticated client
\set ON_ERROR_STOP on

\echo '--- catalog: new tables are private and owner-scoped ---'
do $$
begin
    if to_regclass('public.driver_offers') is null
       or to_regclass('public.driver_completed_trips') is null then
        raise exception 'new driver-owned tables are missing';
    end if;

    if not (select relrowsecurity from pg_class where oid = 'public.driver_offers'::regclass)
       or not (select relrowsecurity from pg_class where oid = 'public.driver_completed_trips'::regclass) then
        raise exception 'RLS must be enabled on both new tables';
    end if;

    if not exists (
        select 1 from information_schema.columns
        where table_schema = 'public' and table_name = 'driver_offers'
          and column_name = 'owner_id' and is_nullable = 'NO'
          and column_default ilike '%auth.uid()%'
    ) or not exists (
        select 1 from information_schema.columns
        where table_schema = 'public' and table_name = 'driver_completed_trips'
          and column_name = 'owner_id' and is_nullable = 'NO'
          and column_default ilike '%auth.uid()%'
    ) then
        raise exception 'owner_id must be NOT NULL with server default auth.uid()';
    end if;

    if has_table_privilege('anon', 'public.driver_offers', 'SELECT')
       or has_table_privilege('anon', 'public.driver_offers', 'INSERT')
       or has_table_privilege('anon', 'public.driver_offers', 'UPDATE')
       or has_table_privilege('anon', 'public.driver_offers', 'DELETE')
       or has_table_privilege('anon', 'public.driver_completed_trips', 'SELECT')
       or has_table_privilege('anon', 'public.driver_completed_trips', 'INSERT')
       or has_table_privilege('anon', 'public.driver_completed_trips', 'UPDATE')
       or has_table_privilege('anon', 'public.driver_completed_trips', 'DELETE') then
        raise exception 'anon must have zero privileges on the new private tables';
    end if;

    if not has_table_privilege('authenticated', 'public.driver_offers', 'SELECT')
       or not has_table_privilege('authenticated', 'public.driver_offers', 'INSERT')
       or not has_table_privilege('authenticated', 'public.driver_completed_trips', 'SELECT')
       or not has_table_privilege('authenticated', 'public.driver_completed_trips', 'INSERT') then
        raise exception 'authenticated must have SELECT+INSERT on the new tables';
    end if;

    if has_table_privilege('authenticated', 'public.driver_offers', 'UPDATE')
       or has_table_privilege('authenticated', 'public.driver_offers', 'DELETE')
       or has_table_privilege('authenticated', 'public.driver_completed_trips', 'UPDATE')
       or has_table_privilege('authenticated', 'public.driver_completed_trips', 'DELETE') then
        raise exception 'authenticated must not have UPDATE/DELETE on driver history';
    end if;

    if (select count(*) from pg_policies
        where schemaname = 'public'
          and tablename in ('driver_offers', 'driver_completed_trips')) <> 4 then
        raise exception 'expected exactly 4 policies (owner SELECT/INSERT on each table)';
    end if;

    if exists (
        select 1 from pg_policies
        where schemaname = 'public'
          and tablename in ('driver_offers', 'driver_completed_trips')
          and (roles = array['public']::name[] or roles && array['anon']::name[])
    ) then
        raise exception 'anon/PUBLIC must not have policies on the new private tables';
    end if;

    if exists (
        select 1 from pg_policies
        where schemaname = 'public'
          and tablename in ('driver_offers', 'driver_completed_trips')
          and cmd not in ('SELECT', 'INSERT')
    ) then
        raise exception 'only SELECT/INSERT policies are allowed on driver history';
    end if;

    if (select count(*) from public.driver_offers) <> 0
       or (select count(*) from public.driver_completed_trips) <> 0 then
        raise exception 'legacy rows must not be backfilled into the new tables';
    end if;
end
$$;

\echo '--- catalog: legacy public behavior is untouched ---'
do $$
begin
    if not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'trips'
          and policyname = 'Allow anon read trips' and cmd = 'SELECT'
          and qual = 'true'
    ) or not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'trips'
          and policyname = 'Allow anon insert trips' and cmd = 'INSERT'
          and with_check = 'true'
    ) or not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'completed_trips'
          and policyname = 'Allow anon read completed trips' and cmd = 'SELECT'
          and qual = 'true'
    ) or not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'completed_trips'
          and policyname = 'Allow anon insert completed trips' and cmd = 'INSERT'
          and with_check = 'true'
    ) then
        raise exception 'legacy public policies must not be changed by this migration';
    end if;

    if not has_table_privilege('anon', 'public.trips', 'SELECT')
       or not has_table_privilege('anon', 'public.trips', 'INSERT')
       or not has_table_privilege('anon', 'public.completed_trips', 'SELECT')
       or not has_table_privilege('anon', 'public.completed_trips', 'INSERT') then
        raise exception 'legacy anon grants must not be changed by this migration';
    end if;

    if exists (
        select 1 from pg_trigger
        where tgrelid in ('public.trips'::regclass, 'public.completed_trips'::regclass)
          and not tgisinternal
    ) then
        raise exception 'new driver history must not install triggers on legacy tables';
    end if;

    if exists (
        select 1 from pg_rules
        where schemaname = 'public' and tablename in ('trips', 'completed_trips')
    ) then
        raise exception 'new driver history must not install rules on legacy tables';
    end if;

    if (select count(*) from public.trips) <> 1
       or (select count(*) from public.completed_trips) <> 1 then
        raise exception 'legacy history rows must be unchanged';
    end if;
end
$$;

\echo '--- anon: denied on new tables, still allowed on legacy history ---'
set role anon;

\set ON_ERROR_STOP 0
select count(*) from public.driver_offers;
\if :ERROR
    \echo 'PASS: anon cannot read driver_offers'
\else
    \echo 'FAIL: anon read driver_offers'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

select count(*) from public.driver_completed_trips;
\if :ERROR
    \echo 'PASS: anon cannot read driver_completed_trips'
\else
    \echo 'FAIL: anon read driver_completed_trips'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

insert into public.driver_offers
    ("timestamp", fare, total_distance_km, total_duration_min, operating_cost,
     net_profit, margin_percentage, net_rate_per_km, hourly_rate, category, is_profitable)
values
    (1700000000000, 5.00, 10.0, 30, 1.00, 4.00, 80.00, 0.40, 8.00, 'GOOD', true);
\if :ERROR
    \echo 'PASS: anon cannot write driver_offers'
\else
    \echo 'FAIL: anon wrote driver_offers'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

insert into public.driver_completed_trips
    (estimated_pay, actual_pay, estimated_distance_km, estimated_duration_min,
     actual_duration_min, profit_category)
values
    (5.00, 5.50, 10.0, 30, 32, 'GOOD');
\if :ERROR
    \echo 'PASS: anon cannot write driver_completed_trips'
\else
    \echo 'FAIL: anon wrote driver_completed_trips'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\set ON_ERROR_STOP 1

-- Legacy reads (and legacy inserts used by old APKs) still work.
select count(*) as legacy_offers_visible
from public.trips
\gset
\if :legacy_offers_visible <> 1
    \echo 'FAIL: anon lost legacy public.trips read access'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\echo 'PASS: anon still reads legacy public.trips'

select count(*) as legacy_completed_visible
from public.completed_trips
\gset
\if :legacy_completed_visible <> 1
    \echo 'FAIL: anon lost legacy public.completed_trips read access'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\echo 'PASS: anon still reads legacy public.completed_trips'

begin;
insert into public.trips (raw_text, fare) values ('anon legacy write probe', 1.00);
select count(*) as legacy_offers_after_insert
from public.trips
\gset
rollback;
\if :legacy_offers_after_insert <> 2
    \echo 'FAIL: anon lost legacy public.trips insert access'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\echo 'PASS: anon legacy public.trips insert still works'

reset role;

\echo '--- authenticated A: server-assigned ownership and own-row reads ---'
set role authenticated;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);

insert into public.driver_offers
    (client_event_id, "timestamp", fare, total_distance_km, total_duration_min,
     operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate,
     category, is_profitable)
values
    ('offer-a-1', 1700000000000, 5.00, 10.0, 30, 1.00, 4.00, 80.00, 0.40, 8.00,
     'GOOD', true);

insert into public.driver_completed_trips
    (client_event_id, started_at, completed_at, estimated_pay, actual_pay,
     estimated_distance_km, estimated_duration_min, actual_duration_min,
     profit_category, driver_verdict)
values
    ('completed-a-1', '2026-12-04T10:00:00Z', '2026-12-04T10:30:00Z', 5.00, 5.50,
     10.0, 30, 32, 'GOOD', 'OK');

select count(*) as a_offers
from public.driver_offers
\gset
\if :a_offers <> 1
    \echo 'FAIL: A cannot read its own offer row'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
select count(*) as a_offers_owned
from public.driver_offers
where owner_id = '11111111-1111-1111-1111-111111111111'
\gset
\if :a_offers_owned <> 1
    \echo 'FAIL: owner_id was not defaulted to auth.uid() for A'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
select count(*) as a_completed
from public.driver_completed_trips
\gset
\if :a_completed <> 1
    \echo 'FAIL: A cannot read its own completed-trip row'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\echo 'PASS: A reads exactly its own rows; owner_id defaulted server-side'

\echo '--- authenticated B: A rows are invisible ---'
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false);

select count(*) as b_offers_before
from public.driver_offers
\gset
\if :b_offers_before <> 0
    \echo 'FAIL: B can see A offer rows'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
select count(*) as b_completed_before
from public.driver_completed_trips
\gset
\if :b_completed_before <> 0
    \echo 'FAIL: B can see A completed-trip rows'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

insert into public.driver_offers
    (client_event_id, "timestamp", fare, total_distance_km, total_duration_min,
     operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate,
     category, is_profitable)
values
    ('offer-b-1', 1700000003600, 6.00, 12.0, 32, 1.20, 4.80, 80.00, 0.40, 9.00,
     'GOOD', true);

insert into public.driver_completed_trips
    (client_event_id, started_at, completed_at, estimated_pay, actual_pay,
     estimated_distance_km, estimated_duration_min, actual_duration_min,
     profit_category, driver_verdict)
values
    ('completed-b-1', '2026-12-04T11:00:00Z', '2026-12-04T11:40:00Z', 6.00, 6.25,
     12.0, 32, 40, 'GOOD', 'OK');

select count(*) as b_offers_after
from public.driver_offers
\gset
\if :b_offers_after <> 1
    \echo 'FAIL: B must see only its own offer row'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
select count(*) as b_completed_after
from public.driver_completed_trips
\gset
\if :b_completed_after <> 1
    \echo 'FAIL: B must see only its own completed-trip row'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\echo 'PASS: B sees only its own rows'

\echo '--- authenticated A: spoofed owner, update, delete and duplicate are rejected ---'
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);

\set ON_ERROR_STOP 0
insert into public.driver_offers
    (owner_id, client_event_id, "timestamp", fare, total_distance_km,
     total_duration_min, operating_cost, net_profit, margin_percentage,
     net_rate_per_km, hourly_rate, category, is_profitable)
values
    ('22222222-2222-2222-2222-222222222222', 'spoofed-owner', 1700000007200, 5.00,
     10.0, 30, 1.00, 4.00, 80.00, 0.40, 8.00, 'GOOD', true);
\if :ERROR
    \echo 'PASS: A cannot insert a row owned by B'
\else
    \echo 'FAIL: A inserted a row owned by B'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

update public.driver_offers set fare = 6.00 where client_event_id = 'offer-a-1';
\if :ERROR
    \echo 'PASS: authenticated UPDATE is denied'
\else
    \echo 'FAIL: authenticated UPDATE succeeded'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

delete from public.driver_completed_trips where client_event_id = 'completed-a-1';
\if :ERROR
    \echo 'PASS: authenticated DELETE is denied'
\else
    \echo 'FAIL: authenticated DELETE succeeded'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif

insert into public.driver_offers
    (client_event_id, "timestamp", fare, total_distance_km, total_duration_min,
     operating_cost, net_profit, margin_percentage, net_rate_per_km, hourly_rate,
     category, is_profitable)
values
    ('offer-a-1', 1700000009000, 5.00, 10.0, 30, 1.00, 4.00, 80.00, 0.40, 8.00,
     'GOOD', true);
\if :ERROR
    \echo 'PASS: duplicate (owner_id, client_event_id) is rejected'
\else
    \echo 'FAIL: duplicate owner/client idempotency key was accepted'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\set ON_ERROR_STOP 1

reset role;

\echo '--- ownership is immutable even for the table owner ---'
\set ON_ERROR_STOP 0
update public.driver_offers
set owner_id = '22222222-2222-2222-2222-222222222222'
where client_event_id = 'offer-a-1';
\if :ERROR
    \echo 'PASS: owner_id cannot be reassigned'
\else
    \echo 'FAIL: owner_id was reassigned'
    \set ON_ERROR_STOP on
    do $$ begin raise exception 'driver history boundary assertion failed'; end $$;
\endif
\set ON_ERROR_STOP 1

\echo '--- final: no double-write into legacy public history ---'
do $$
begin
    if (select count(*) from public.driver_offers) <> 2
       or (select count(*) from public.driver_completed_trips) <> 2 then
        raise exception 'expected exactly two new rows per private table';
    end if;

    if (select count(*) from public.driver_offers
        where owner_id = '11111111-1111-1111-1111-111111111111') <> 1
       or (select count(*) from public.driver_offers
        where owner_id = '22222222-2222-2222-2222-222222222222') <> 1
       or (select count(*) from public.driver_completed_trips
        where owner_id = '11111111-1111-1111-1111-111111111111') <> 1
       or (select count(*) from public.driver_completed_trips
        where owner_id = '22222222-2222-2222-2222-222222222222') <> 1 then
        raise exception 'new rows must be attributed to the correct driver';
    end if;

    if (select count(*) from public.trips) <> 1
       or (select raw_text from public.trips) <> 'legacy offer row - public history unchanged' then
        raise exception 'legacy public.trips was modified or double-written';
    end if;

    if (select count(*) from public.completed_trips) <> 1
       or (select offer_raw_text from public.completed_trips)
            <> 'legacy completed row - public history unchanged' then
        raise exception 'legacy public.completed_trips was modified or double-written';
    end if;
end
$$;

\echo 'ALL DRIVER HISTORY RLS CHECKS PASSED'
