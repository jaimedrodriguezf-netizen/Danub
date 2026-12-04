-- Legacy compatibility fixture.
--
-- Production currently lets anon/authenticated read BOTH legacy trip tables
-- (and legacy clients insert into them). This fixture mirrors only that known
-- behavior so the test can prove the new migration leaves it untouched.
-- Column lists are abbreviated; policy behavior is the compatibility contract.
\set ON_ERROR_STOP on

do $$
begin
    if to_regclass('public.trips') is not null
       or to_regclass('public.completed_trips') is not null
       or to_regclass('public.driver_offers') is not null
       or to_regclass('public.driver_completed_trips') is not null then
        raise exception
            'refusing to seed legacy fixture: target database already has schema objects';
    end if;
end
$$;

create table public.trips (
    id bigserial primary key,
    created_at timestamptz not null default now(),
    raw_text text,
    fare numeric(10,2) not null
);

create table public.completed_trips (
    id uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    offer_raw_text text,
    actual_pay numeric(10,2) not null
);

alter table public.trips enable row level security;
alter table public.completed_trips enable row level security;

create policy "Allow anon insert trips" on public.trips
    for insert with check (true);
create policy "Allow anon read trips" on public.trips
    for select using (true);
create policy "Allow anon insert completed trips" on public.completed_trips
    for insert with check (true);
create policy "Allow anon read completed trips" on public.completed_trips
    for select using (true);

grant select, insert on table public.trips, public.completed_trips to anon, authenticated;
grant usage, select on sequence public.trips_id_seq to anon, authenticated;

-- These rows represent pre-change (legacy) history. They must stay public and
-- must never be copied into the new owner-scoped tables.
insert into public.trips (raw_text, fare)
values ('legacy offer row - public history unchanged', 3.50);

insert into public.completed_trips (offer_raw_text, actual_pay)
values ('legacy completed row - public history unchanged', 4.25);
