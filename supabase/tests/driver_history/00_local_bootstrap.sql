-- Local-only bootstrap for the driver-history RLS test.
-- NEVER run against production or a Supabase project: it creates local role
-- shims and a local auth.uid() equivalent for a throwaway PostgreSQL database.
\set ON_ERROR_STOP on

do $$
begin
    if to_regclass('public.trips') is not null
       or to_regclass('public.completed_trips') is not null
       or to_regclass('public.driver_offers') is not null
       or to_regclass('public.driver_completed_trips') is not null then
        raise exception
            'refusing to bootstrap: target database is not empty (production-like schema detected)';
    end if;
end
$$;

do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'create role anon nologin noinherit';
    end if;
    if not exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'create role authenticated nologin noinherit';
    end if;
end
$$;

create schema if not exists auth;

create table if not exists auth.users (
    id uuid primary key,
    email text
);

-- Mirrors Supabase auth.uid(): the JWT subject claim set on the connection.
create or replace function auth.uid()
returns uuid
language sql
stable
as $$
    select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;

grant usage on schema auth to anon, authenticated;
grant execute on function auth.uid() to anon, authenticated;

insert into auth.users (id, email) values
    ('11111111-1111-1111-1111-111111111111', 'driver-a@example.test'),
    ('22222222-2222-2222-2222-222222222222', 'driver-b@example.test')
on conflict (id) do nothing;
