-- Rating RPC variant that also lets the driver report the actual pay when OCR could not read it.
-- The old 6-argument rate_completed_trip stays intact for already-published APKs.

CREATE OR REPLACE FUNCTION public.rate_completed_trip_with_pay(
    p_started_at timestamptz,
    p_completed_at timestamptz,
    p_rating smallint,
    p_reason text,
    p_comment text,
    p_payment_match text,
    p_actual_pay numeric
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
    IF p_actual_pay IS NOT NULL AND p_actual_pay < 0 THEN
        RAISE EXCEPTION 'actual pay must not be negative';
    END IF;

    UPDATE public.completed_trips
       SET driver_rating = p_rating,
           rating_reason = p_reason,
           rating_comment = p_comment,
           payment_match = p_payment_match,
           actual_pay = CASE WHEN p_actual_pay IS NULL THEN actual_pay ELSE p_actual_pay END
     WHERE started_at = p_started_at
       AND completed_at = p_completed_at;

    GET DIAGNOSTICS updated_count = ROW_COUNT;
    RETURN updated_count;
END;
$$;

REVOKE ALL ON FUNCTION public.rate_completed_trip_with_pay(timestamptz, timestamptz, smallint, text, text, text, numeric) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.rate_completed_trip_with_pay(timestamptz, timestamptz, smallint, text, text, text, numeric) TO anon, authenticated;
