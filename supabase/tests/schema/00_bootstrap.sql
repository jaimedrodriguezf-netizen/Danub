-- Local-only bootstrap for schema/RLS tests in a throwaway container.
-- NEVER run against production.
\set ON_ERROR_STOP on

-- Supabase's local image ships event triggers that call pg_graphql metadata hooks;
-- they fail on bare extension DDL in a throwaway container. Disable them locally.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_event_trigger WHERE evtname = 'pgrst_ddl_watch') THEN
        EXECUTE 'ALTER EVENT TRIGGER pgrst_ddl_watch DISABLE';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_event_trigger WHERE evtname = 'pgrst_drop_watch') THEN
        EXECUTE 'ALTER EVENT TRIGGER pgrst_drop_watch DISABLE';
    END IF;
END
$$;

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pgtap;

-- Local auth shim mirroring Supabase's request JWT subject claim.
CREATE SCHEMA IF NOT EXISTS auth;
CREATE TABLE IF NOT EXISTS auth.users (
    id uuid PRIMARY KEY,
    email text
);
CREATE OR REPLACE FUNCTION auth.uid()
RETURNS uuid
LANGUAGE sql
STABLE
AS $$
    SELECT NULLIF(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;

GRANT USAGE ON SCHEMA auth TO anon, authenticated;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated;

DO $$
BEGIN
    IF to_regclass('public.trips') IS NOT NULL THEN
        RAISE EXCEPTION 'refusing bootstrap: target database already has public.trips';
    END IF;
END
$$;
