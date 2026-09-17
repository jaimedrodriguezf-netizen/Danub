-- ============================================================
-- Supabase Schema for Uber Profit Analyzer
-- Run this in your Supabase SQL Editor:
-- ============================================================

CREATE TABLE IF NOT EXISTS public.trips (
    id BIGSERIAL PRIMARY KEY,
    local_id BIGINT,
    timestamp BIGINT NOT NULL,
    created_at TIMESTAMPTZ DEFAULT NOW(),
    raw_text TEXT,
    fare NUMERIC(10,2) NOT NULL,
    pickup_distance_km NUMERIC(10,2) DEFAULT 0,
    pickup_duration_min INT DEFAULT 0,
    trip_distance_km NUMERIC(10,2) DEFAULT 0,
    trip_duration_min INT DEFAULT 0,
    total_distance_km NUMERIC(10,2) NOT NULL,
    total_duration_min INT NOT NULL,
    operating_cost NUMERIC(10,2) NOT NULL,
    net_profit NUMERIC(10,2) NOT NULL,
    margin_percentage NUMERIC(5,2) NOT NULL,
    net_rate_per_km NUMERIC(10,2) NOT NULL,
    hourly_rate NUMERIC(10,2) NOT NULL,
    category TEXT NOT NULL,
    is_profitable BOOLEAN NOT NULL
);

-- Enable Row Level Security (RLS)
ALTER TABLE public.trips ENABLE ROW LEVEL SECURITY;

-- Allow insert and select for authenticated & anon clients with anon key
CREATE POLICY "Allow anon insert trips" ON public.trips
    FOR INSERT WITH CHECK (true);

CREATE POLICY "Allow anon read trips" ON public.trips
    FOR SELECT USING (true);
