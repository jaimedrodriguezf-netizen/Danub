-- Track when a feedback report was reviewed/triaged without conflating it with being fixed.
-- Fix state remains in status/is_bug/is_resolved/resolved_at/fixed_in_version.
-- Idempotent.

ALTER TABLE public.feedback_reports
    ADD COLUMN IF NOT EXISTS reviewed_at timestamptz;

COMMENT ON COLUMN public.feedback_reports.reviewed_at IS
    'Timestamp when the report was reviewed/triaged; NULL means unreviewed. Fix state uses status, is_bug, is_resolved, resolved_at and fixed_in_version.';

CREATE INDEX IF NOT EXISTS idx_feedback_reports_pending_unreviewed
    ON public.feedback_reports (created_at)
    WHERE status = 'pending' AND reviewed_at IS NULL;
