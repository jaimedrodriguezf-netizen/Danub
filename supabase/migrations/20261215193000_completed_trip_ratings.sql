-- End-of-trip driver rating + payment comparison for completed trips.
-- Additive columns on both completed-trip tables; public legacy rows are rated through
-- the narrow security-definer RPC, while private rows use an owner-scoped UPDATE policy.

ALTER TABLE public.completed_trips
    ADD COLUMN IF NOT EXISTS driver_rating smallint,
    ADD COLUMN IF NOT EXISTS rating_reason text,
    ADD COLUMN IF NOT EXISTS rating_comment text,
    ADD COLUMN IF NOT EXISTS payment_match text;

ALTER TABLE public.driver_completed_trips
    ADD COLUMN IF NOT EXISTS driver_rating smallint,
    ADD COLUMN IF NOT EXISTS rating_reason text,
    ADD COLUMN IF NOT EXISTS rating_comment text,
    ADD COLUMN IF NOT EXISTS payment_match text;

CREATE INDEX IF NOT EXISTS completed_trips_started_completed_idx
    ON public.completed_trips (started_at, completed_at);

CREATE INDEX IF NOT EXISTS driver_completed_trips_owner_started_completed_idx
    ON public.driver_completed_trips (owner_id, started_at, completed_at);

-- Owner-scoped rating update for the private history table.
GRANT UPDATE ON TABLE public.driver_completed_trips TO authenticated;

DROP POLICY IF EXISTS driver_completed_trips_update_own ON public.driver_completed_trips;
CREATE POLICY driver_completed_trips_update_own ON public.driver_completed_trips
    FOR UPDATE TO authenticated
    USING (owner_id = auth.uid())
    WITH CHECK (owner_id = auth.uid());

-- Public legacy completed trips are insert/select-only for the anon client; ratings
-- are written through this narrow function that only touches the rating columns.
CREATE OR REPLACE FUNCTION public.rate_completed_trip(
    p_started_at timestamptz,
    p_completed_at timestamptz,
    p_rating smallint,
    p_reason text,
    p_comment text,
    p_payment_match text
) RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    updated_count integer;
BEGIN
    IF p_rating IS NULL OR p_rating < 1 OR p_rating > 5 THEN
        RAISE EXCEPTION 'rating must be between 1 and 5';
    END IF;
    IF p_reason IS NOT NULL AND length(p_reason) > 64 THEN
        RAISE EXCEPTION 'rating reason is too long';
    END IF;
    IF p_comment IS NOT NULL AND length(p_comment) > 500 THEN
        RAISE EXCEPTION 'rating comment is too long';
    END IF;
    IF p_payment_match IS NOT NULL AND p_payment_match NOT IN ('SAME', 'MORE', 'LESS', 'UNKNOWN') THEN
        RAISE EXCEPTION 'invalid payment match';
    END IF;

    UPDATE public.completed_trips
       SET driver_rating = p_rating,
           rating_reason = p_reason,
           rating_comment = p_comment,
           payment_match = p_payment_match
     WHERE started_at = p_started_at
       AND completed_at = p_completed_at;

    GET DIAGNOSTICS updated_count = ROW_COUNT;
    RETURN updated_count;
END;
$$;

REVOKE ALL ON FUNCTION public.rate_completed_trip(timestamptz, timestamptz, smallint, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.rate_completed_trip(timestamptz, timestamptz, smallint, text, text, text) TO anon, authenticated;
