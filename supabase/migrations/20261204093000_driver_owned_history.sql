-- ============================================================
-- Driver-owned private offer / completed-trip history (DRAFT)
-- ============================================================
-- Goal (spec S3-S5): every new offer and completed trip is owned by the
-- authenticated driver so each account can export only its own rows.
--
-- Safety properties of this migration:
--   * New tables only. Legacy public.trips / public.completed_trips are NOT
--     altered, their existing policies are NOT touched, and NO rows are copied
--     into the new tables (zero backfill, zero heuristic ownership mapping).
--   * Ownership is server-assigned: owner_id defaults to auth.uid() and every
--     insert must keep owner_id = auth.uid().
--   * Least privilege: anon has no privileges at all on these tables, and
--     authenticated gets SELECT + INSERT only (no UPDATE, no DELETE).
--   * owner_id is additionally immutable via trigger (defense in depth).
--   * Old APKs keep using the legacy public tables unchanged. The client
--     cutover (writes go only to these tables once an account is signed in)
--     is a separate task; this migration deliberately does not change legacy
--     policies or add triggers/rules that write to legacy history.
--
-- Draft only: not applied to production by this change.
-- ============================================================

-- ------------------------------------------------------------
-- Offers (driver-owned counterpart of public.trips)
-- ------------------------------------------------------------
create table if not exists public.driver_offers (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null default auth.uid()
        references auth.users (id) on delete cascade,
    -- Client-generated idempotency key, unique per driver when supplied.
    client_event_id text,
    local_id bigint,
    "timestamp" bigint not null,
    created_at timestamptz not null default now(),
    raw_text text,
    fare numeric(10,2) not null,
    pickup_distance_km numeric(10,2) not null default 0,
    pickup_duration_min int not null default 0,
    trip_distance_km numeric(10,2) not null default 0,
    trip_duration_min int not null default 0,
    total_distance_km numeric(10,2) not null,
    total_duration_min int not null,
    operating_cost numeric(10,2) not null,
    net_profit numeric(10,2) not null,
    margin_percentage numeric(5,2) not null,
    net_rate_per_km numeric(10,2) not null,
    hourly_rate numeric(10,2) not null,
    category text not null,
    is_profitable boolean not null,
    constraint driver_offers_owner_client_event_key
        unique (owner_id, client_event_id)
);

-- ------------------------------------------------------------
-- Completed trips (driver-owned counterpart of public.completed_trips)
-- ------------------------------------------------------------
create table if not exists public.driver_completed_trips (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null default auth.uid()
        references auth.users (id) on delete cascade,
    client_event_id text,
    created_at timestamptz not null default now(),
    started_at timestamptz,
    completed_at timestamptz,
    estimated_pay numeric(10,2) not null,
    actual_pay numeric(10,2) not null,
    estimated_distance_km numeric(10,2) not null,
    estimated_duration_min int not null,
    actual_duration_min int not null,
    profit_category text not null,
    driver_verdict text not null default 'OK',
    driver_notes text,
    offer_raw_text text,
    app_version text,
    device_info text,
    constraint driver_completed_trips_owner_client_event_key
        unique (owner_id, client_event_id)
);

comment on table public.driver_offers is
    'Driver-owned offer history (draft). Private: authenticated owner-only RLS. '
    'Legacy public.trips is not backfilled and remains unchanged for old clients.';
comment on table public.driver_completed_trips is
    'Driver-owned completed-trip history (draft). Private: authenticated owner-only RLS. '
    'Legacy public.completed_trips is not backfilled and remains unchanged for old clients.';

-- Owner-scoped export/read path.
create index if not exists driver_offers_owner_created_idx
    on public.driver_offers (owner_id, created_at desc);
create index if not exists driver_completed_trips_owner_created_idx
    on public.driver_completed_trips (owner_id, created_at desc);

-- ------------------------------------------------------------
-- Row level security: owner-scoped SELECT + INSERT only
-- ------------------------------------------------------------
alter table public.driver_offers enable row level security;
alter table public.driver_completed_trips enable row level security;

-- Explicit least privilege. Supabase default privileges may have granted these
-- roles on new tables, so revoke before granting the intended minimum.
revoke all on table public.driver_offers from public;
revoke all on table public.driver_offers from anon;
revoke all on table public.driver_offers from authenticated;
revoke all on table public.driver_completed_trips from public;
revoke all on table public.driver_completed_trips from anon;
revoke all on table public.driver_completed_trips from authenticated;

grant select, insert on table public.driver_offers to authenticated;
grant select, insert on table public.driver_completed_trips to authenticated;

drop policy if exists "driver_offers_select_own" on public.driver_offers;
create policy "driver_offers_select_own" on public.driver_offers
    for select to authenticated
    using (owner_id = auth.uid());

drop policy if exists "driver_offers_insert_own" on public.driver_offers;
create policy "driver_offers_insert_own" on public.driver_offers
    for insert to authenticated
    with check (owner_id = auth.uid());

drop policy if exists "driver_completed_trips_select_own" on public.driver_completed_trips;
create policy "driver_completed_trips_select_own" on public.driver_completed_trips
    for select to authenticated
    using (owner_id = auth.uid());

drop policy if exists "driver_completed_trips_insert_own" on public.driver_completed_trips;
create policy "driver_completed_trips_insert_own" on public.driver_completed_trips
    for insert to authenticated
    with check (owner_id = auth.uid());

-- ------------------------------------------------------------
-- Ownership is immutable (no UPDATE grant exists; this also protects
-- administrative/table-owner updates).
-- ------------------------------------------------------------
create or replace function public.driver_history_owner_is_immutable()
returns trigger
language plpgsql
set search_path = pg_catalog, public
as $$
begin
    if new.owner_id is distinct from old.owner_id then
        raise exception 'owner_id is immutable for driver history rows'
            using errcode = '42501';
    end if;
    return new;
end;
$$;

drop trigger if exists driver_offers_owner_immutable on public.driver_offers;
create trigger driver_offers_owner_immutable
    before update on public.driver_offers
    for each row execute function public.driver_history_owner_is_immutable();

drop trigger if exists driver_completed_trips_owner_immutable on public.driver_completed_trips;
create trigger driver_completed_trips_owner_immutable
    before update on public.driver_completed_trips
    for each row execute function public.driver_history_owner_is_immutable();
