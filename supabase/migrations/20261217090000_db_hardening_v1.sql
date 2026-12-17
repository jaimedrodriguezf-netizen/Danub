-- Hardening v1 for the Danub core schema.
-- Tested locally against supabase/tests/schema before any production rollout.
-- NOTE: legacy tables become service-role-only; publish the v1 app cutover
-- before applying this migration to production.

-- 1) Private history constraints and idempotency/natural uniqueness.
ALTER TABLE public.driver_offers
    ALTER COLUMN client_event_id SET NOT NULL;

ALTER TABLE public.driver_completed_trips
    ALTER COLUMN client_event_id SET NOT NULL,
    ALTER COLUMN started_at SET NOT NULL,
    ALTER COLUMN completed_at SET NOT NULL;

-- Production data was checked: 58/58 distinct (owner_id, started_at, completed_at).
CREATE UNIQUE INDEX IF NOT EXISTS driver_completed_trips_owner_natural_trip_key
    ON public.driver_completed_trips (owner_id, started_at, completed_at);

ALTER TABLE public.driver_completed_trips
    ADD CONSTRAINT driver_completed_trips_rating_range_check
        CHECK (driver_rating IS NULL OR driver_rating BETWEEN 1 AND 5),
    ADD CONSTRAINT driver_completed_trips_payment_match_check
        CHECK (payment_match IS NULL OR payment_match IN ('SAME', 'MORE', 'LESS', 'UNKNOWN'));

ALTER TABLE public.completed_trips
    ADD CONSTRAINT completed_trips_rating_range_check
        CHECK (driver_rating IS NULL OR driver_rating BETWEEN 1 AND 5),
    ADD CONSTRAINT completed_trips_payment_match_check
        CHECK (payment_match IS NULL OR payment_match IN ('SAME', 'MORE', 'LESS', 'UNKNOWN'));

-- 2) Feedback reports: NOT NULL/defaults, length limits, restricted insert fields.
UPDATE public.feedback_reports SET created_at = now() WHERE created_at IS NULL;
UPDATE public.feedback_reports SET status = 'pending' WHERE status IS NULL;
UPDATE public.feedback_reports SET is_resolved = false WHERE is_resolved IS NULL;

ALTER TABLE public.feedback_reports
    ALTER COLUMN created_at SET DEFAULT now(),
    ALTER COLUMN created_at SET NOT NULL,
    ALTER COLUMN status SET DEFAULT 'pending',
    ALTER COLUMN status SET NOT NULL,
    ALTER COLUMN is_resolved SET DEFAULT false,
    ALTER COLUMN is_resolved SET NOT NULL;

ALTER TABLE public.feedback_reports
    ADD CONSTRAINT feedback_reports_status_check
        CHECK (status IN ('pending', 'in_review', 'confirmed_bug', 'not_a_bug', 'resolved')),
    ADD CONSTRAINT feedback_reports_driver_notes_len
        CHECK (driver_notes IS NULL OR length(driver_notes) <= 2000),
    ADD CONSTRAINT feedback_reports_ocr_raw_text_len
        CHECK (ocr_raw_text IS NULL OR length(ocr_raw_text) <= 20000),
    ADD CONSTRAINT feedback_reports_resolution_notes_len
        CHECK (resolution_notes IS NULL OR length(resolution_notes) <= 4000);

DROP POLICY IF EXISTS "Allow public insert to feedback_reports" ON public.feedback_reports;
CREATE POLICY "Allow public insert to feedback_reports" ON public.feedback_reports
    FOR INSERT TO anon, authenticated
    WITH CHECK (status = 'pending' AND is_resolved = false);

REVOKE ALL ON TABLE public.feedback_reports FROM anon, authenticated;
GRANT INSERT ON TABLE public.feedback_reports TO anon, authenticated;

-- 3) Driver shifts become owner-scoped.
ALTER TABLE public.driver_shifts
    ADD COLUMN IF NOT EXISTS owner_id uuid REFERENCES auth.users(id) ON DELETE CASCADE;

-- Existing single-driver rows can be attributed when exactly one private owner exists.
DO $$
DECLARE
    sole_owner uuid;
BEGIN
    IF EXISTS (SELECT 1 FROM public.driver_shifts WHERE owner_id IS NULL) THEN
        IF (SELECT count(DISTINCT owner_id) FROM public.driver_offers) = 1 THEN
            SELECT min(owner_id::text)::uuid INTO sole_owner FROM public.driver_offers;
            UPDATE public.driver_shifts SET owner_id = sole_owner WHERE owner_id IS NULL;
        END IF;
    END IF;
    IF EXISTS (SELECT 1 FROM public.driver_shifts WHERE owner_id IS NULL) THEN
        RAISE EXCEPTION 'driver_shifts has rows without an owner; assign an owner before hardening';
    END IF;
END
$$;

ALTER TABLE public.driver_shifts
    ALTER COLUMN owner_id SET DEFAULT auth.uid(),
    ALTER COLUMN owner_id SET NOT NULL;

ALTER TABLE public.driver_shifts
    DROP CONSTRAINT IF EXISTS driver_shifts_date_device_key;
ALTER TABLE public.driver_shifts
    ADD CONSTRAINT driver_shifts_owner_date_key UNIQUE (owner_id, date);

DROP POLICY IF EXISTS "Allow anon insert on driver_shifts" ON public.driver_shifts;
DROP POLICY IF EXISTS "Allow anon select on driver_shifts" ON public.driver_shifts;
DROP POLICY IF EXISTS "Allow anon update on driver_shifts" ON public.driver_shifts;
CREATE POLICY driver_shifts_insert_own ON public.driver_shifts
    FOR INSERT TO authenticated WITH CHECK (owner_id = auth.uid());
CREATE POLICY driver_shifts_select_own ON public.driver_shifts
    FOR SELECT TO authenticated USING (owner_id = auth.uid());
CREATE POLICY driver_shifts_update_own ON public.driver_shifts
    FOR UPDATE TO authenticated USING (owner_id = auth.uid()) WITH CHECK (owner_id = auth.uid());

REVOKE ALL ON TABLE public.driver_shifts FROM anon, authenticated;
GRANT SELECT, INSERT, UPDATE ON TABLE public.driver_shifts TO authenticated;

-- 4) Legacy public history tables become service-role-only (no client policies/grants).
DROP POLICY IF EXISTS "Allow anon insert" ON public.trips;
DROP POLICY IF EXISTS "Allow anon select on trips" ON public.trips;
DROP POLICY IF EXISTS "Allow anon insert on completed_trips" ON public.completed_trips;
DROP POLICY IF EXISTS "Allow anon select on completed_trips" ON public.completed_trips;
REVOKE ALL ON TABLE public.trips, public.completed_trips FROM anon, authenticated;

-- Legacy rating RPCs only target legacy completed_trips; disable client execution too.
REVOKE ALL ON FUNCTION public.rate_completed_trip(timestamptz, timestamptz, smallint, text, text, text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.rate_completed_trip_with_pay(timestamptz, timestamptz, smallint, text, text, text, numeric) FROM PUBLIC, anon, authenticated;

-- 5) Storage bucket limits (only where storage schema exists, i.e. Supabase).
DO $$
BEGIN
    IF to_regclass('storage.buckets') IS NOT NULL THEN
        UPDATE storage.buckets
           SET file_size_limit = 5242880,
               allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'image/webp']::text[]
         WHERE id = 'feedback_screenshots';
    END IF;
END
$$;

-- 6) Diagnostics retention helper (service-role/management only).
CREATE OR REPLACE FUNCTION public.prune_trip_lifecycle_diagnostics(p_keep_days integer DEFAULT 30)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    deleted_count integer;
BEGIN
    DELETE FROM public.trip_lifecycle_diagnostics
     WHERE created_at < now() - make_interval(days => greatest(coalesce(p_keep_days, 30), 1));
    GET DIAGNOSTICS deleted_count = ROW_COUNT;
    RETURN deleted_count;
END;
$$;

REVOKE ALL ON FUNCTION public.prune_trip_lifecycle_diagnostics(integer) FROM PUBLIC, anon, authenticated;
