-- Bounded automatic diagnostics for the trip start/end detector.
-- Stores short screen-text snapshots around trip lifecycle transitions so real Uber
-- completion/rating/earnings screens can be inspected and markers refined.
-- Insert-only for clients; no client select/update/delete.

CREATE TABLE IF NOT EXISTS public.trip_lifecycle_diagnostics (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at timestamptz NOT NULL DEFAULT now(),
    app_version text,
    device_info text,
    source text NOT NULL,
    event_type text NOT NULL,
    old_state text,
    new_state text,
    is_uber_foreground boolean,
    screen_text text,
    extra text
);

CREATE INDEX IF NOT EXISTS trip_lifecycle_diagnostics_created_at_idx
    ON public.trip_lifecycle_diagnostics (created_at DESC);

ALTER TABLE public.trip_lifecycle_diagnostics ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.trip_lifecycle_diagnostics FROM anon, authenticated;
GRANT INSERT ON TABLE public.trip_lifecycle_diagnostics TO anon, authenticated;

DROP POLICY IF EXISTS trip_lifecycle_diagnostics_insert_clients ON public.trip_lifecycle_diagnostics;
CREATE POLICY trip_lifecycle_diagnostics_insert_clients
    ON public.trip_lifecycle_diagnostics
    FOR INSERT TO anon, authenticated
    WITH CHECK (
        length(coalesce(screen_text, '')) <= 1200
        AND length(source) <= 64
        AND length(event_type) <= 64
    );
