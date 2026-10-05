---
name: trip-profit-optimizer
description: >-
  Systematic runbook and tool workflow for analyzing Uber trip offers vs completed trips
  from Supabase in uber-profit-analyzer. Use when analyzing driver daily earnings,
  evaluating zone profitability, comparing offered vs accepted rides, discovering unclassified
  neighborhoods from OCR telemetry, and optimizing Red, Orange, and Green zones.
---

# Trip Profit Optimizer Runbook (Uber Profit Analyzer)

This skill provides the standardized architecture, SQL procedures, and analytical methodology for auditing real-world driver offers (`public.trips`), completed rides (`public.completed_trips`), and user feedback (`public.feedback_reports`) in Supabase to maximize net driver profit per hour and per kilometer, with a strict target of **$60.00 USD net/day** and proactive traffic congestion mitigation.

---

## 1. Daily Financial Target: $60.00 USD Net/Day

The primary benchmark for driver productivity in Quito is **$60.00 USD net in pocket per day** (after gasoline, maintenance, and vehicle wear-and-tear).

### Target Pacing & Hours to Goal
The number of active driving hours required to hit the $60 target depends directly on the driver's hourly net velocity:

| Operating Strategy | Net $/h Rate | Active Hours to $60 | Vehicle Km Run | Efficiency Rating |
| :--- | :---: | :---: | :---: | :--- |
| **All-Offers Acceptor (Sur/Tráfico)** | $5.50/h | **10.9 hours** | ~180 km | 🔴 Destructive wear & fatigue |
| **Standard Mixed Filter** | $8.00/h | **7.5 hours** | ~120 km | 🟠 Acceptable baseline |
| **Strict "Solo Verde" (Cherry-Picking)** | **$12.00/h+** | **5.0 hours** | **~75 km** | 🟢 Optimal profit & longevity |

---

## 2. Traffic & Congestion Telemetry

Traffic is the #1 destroyer of hourly profitability. A $4.00 fare that takes 12 minutes ($20/h) becomes a financial loss if heavy congestion stretches it to 35 minutes ($6.80/h).

### Speed Thresholds (Quito Urban Grid)
- **Fluid (>25 km/h)**: Avenidas periféricas o flujo despejado. El ritmo proyectado se cumple.
- **Moderate (16 – 25 km/h)**: Tráfico normal de ciudad.
- **Congestion Trap (<16 km/h)**: Cuello de botella severo. Veto recomendado a menos que el pago por km supere $0.75/km neto.

### Traffic Delay Factor (Completed Rides)
Using `completed_trips`, the delay delta is:
$$\text{Traffic Delay (min)} = \text{actual\_duration\_min} - \text{estimated\_duration\_min}$$
Corridors with consistent positive deltas (>8 min) must be flagged or avoided during peak hours (07:00–09:30 and 17:30–20:00).

---

## 1. Database Schema Reference

### A. Offers Table (`public.trips`)
Captures all offers displayed by Uber and parsed by the on-device OCR engine.

| Column | Type | Description |
| :--- | :--- | :--- |
| `id` | `bigint` | Primary key identifier |
| `created_at` | `timestamptz` | Exact timestamp offer was detected on screen |
| `fare` | `float8` | Gross fare offered by Uber ($) |
| `pickup_distance_km` | `float8` | Distance to pickup (km) |
| `pickup_duration_min` | `int4` | Estimated time to pickup (min) |
| `trip_distance_km` | `float8` | Distance from pickup to destination (km) |
| `trip_duration_min` | `int4` | Estimated duration of the trip (min) |
| `total_distance_km` | `float8` | Pickup + trip distance (km) |
| `total_duration_min` | `int4` | Pickup + trip duration (min) |
| `operating_cost` | `float8` | Fuel + maintenance + depreciation cost ($) |
| `net_profit` | `float8` | Net profit in hand ($) |
| `margin_percentage` | `float8` | Net margin % |
| `net_rate_per_km` | `float8` | Net rate per kilometer ($/km) |
| `hourly_rate` | `float8` | Projected effective hourly rate ($/h) |
| `category` | `text` | Calculated category (`'GREAT'`, `'GOOD'`, `'ACCEPTABLE'`, `'POOR'`, `'UNKNOWN'`) |
| `is_profitable` | `boolean` | `true` if net profit > 0 and meets minimum criteria |
| `raw_text` | `text` | Full OCR text captured from the screen (contains addresses and sectors) |

### B. Completed Trips Table (`public.completed_trips`)
Captures rides actually driven and completed by the driver.

| Column | Type | Description |
| :--- | :--- | :--- |
| `id` | `uuid` | Unique trip identifier |
| `created_at` | `timestamptz` | Creation timestamp |
| `started_at` | `timestamptz` | Pickup start timestamp |
| `completed_at` | `timestamptz` | Dropoff completion timestamp |
| `estimated_pay` | `numeric` | Pay parsed at offer time ($) |
| `actual_pay` | `numeric` | Final pay credited ($) |
| `estimated_distance_km` | `numeric` | Total estimated km |
| `actual_duration_min` | `int4` | Real elapsed duration (minutes) |
| `profit_category` | `text` | Offer category (`'GREAT'`, `'GOOD'`, `'ACCEPTABLE'`, `'POOR'`) |
| `driver_verdict` | `text` | Post-trip driver review (`'OK'`, `'DISPUTE'`, etc.) |
| `offer_raw_text` | `text` | Original OCR text of the offer |

---

## 2. Core Analysis Workflows (SQL Procedures)

### Workflow 1: Daily Shift Performance Overview
Run this query to inspect global volume, conversion from offers to completed rides, and financial yield:

```sql
SELECT 
  COUNT(DISTINCT t.id) as total_offers_received,
  COUNT(DISTINCT c.id) as total_trips_completed,
  ROUND(COUNT(DISTINCT c.id)::numeric / NULLIF(COUNT(DISTINCT t.id), 0) * 100, 1) as acceptance_rate_pct,
  ROUND(AVG(t.fare)::numeric, 2) as avg_offered_fare,
  ROUND(AVG(c.actual_pay)::numeric, 2) as avg_completed_pay,
  ROUND(AVG(t.net_rate_per_km)::numeric, 3) as avg_net_rate_km,
  ROUND(AVG(t.hourly_rate)::numeric, 2) as avg_projected_hourly_rate
FROM public.trips t
FULL OUTER JOIN public.completed_trips c 
  ON c.created_at::date = t.created_at::date;
```

### Workflow 2: Zone & Sector Economics Ranking
Evaluates which sectors are generating volume vs. which ones generate real profit:

```sql
WITH sector_patterns AS (
  SELECT unnest(ARRAY[
    -- Commercial / High Yield (Green)
    'la carolina', 'inaquito', 'gonzalez suarez', 'cumbaya', 'el batan', 
    'bellavista', 'la mariscal', 'la floresta', 'la pradera', 'quicentro', 
    'granda centeno', 'monteserrin', 'la tola', 'itchimbia',
    -- Residential / South Transit (Orange)
    'solanda', 'chillogallo', 'quitumbe', 'turubamba', 'san bartolo', 
    'el recreo', 'villaflora', 'el calzado', 'la mena', 'chilibulo',
    'ponceano', 'carcelen', 'cotocollao', 'el inca', 'san carlos',
    -- Deadhead Valleys (Orange No-Return)
    'conocoto', 'valle de los chillos', 'san rafael', 'sangolqui', 
    'tumbaco', 'puembo', 'pifo', 'tababela', 'aeropuerto',
    -- Critical Danger (Red)
    'san martin', 'la argelia', 'guamani', 'la ecuatoriana', 'pisuli',
    'roldos', 'carcelen bajo', 'la bota', 'comite del pueblo', 
    'san roque', 'el tejar', 'la libertad', 'la lucha de los pobres'
  ]) as sector
)
SELECT 
  s.sector,
  COUNT(t.id) as offer_count,
  ROUND(AVG(t.fare)::numeric, 2) as avg_fare,
  ROUND(AVG(t.total_distance_km)::numeric, 2) as avg_km,
  ROUND(AVG(t.net_rate_per_km)::numeric, 3) as avg_net_per_km,
  ROUND(AVG(t.hourly_rate)::numeric, 2) as avg_hourly_rate,
  ROUND(AVG(t.margin_percentage)::numeric, 1) as avg_margin_pct
FROM sector_patterns s
JOIN public.trips t ON LOWER(t.raw_text) LIKE '%' || s.sector || '%'
GROUP BY s.sector
ORDER BY offer_count DESC;
```

### Workflow 3: Deadhead & Valley Trap Analysis
Detects long-distance rides with low net rate where return deadhead eliminates driver profits:

```sql
SELECT 
  id,
  created_at,
  fare,
  total_distance_km,
  total_duration_min,
  net_rate_per_km,
  hourly_rate,
  substring(raw_text from 'Viaje: [^\n]+') as route_info,
  raw_text
FROM public.trips
WHERE total_distance_km >= 14.0 
  AND net_rate_per_km < 0.25
ORDER BY total_distance_km DESC
LIMIT 10;
```

### Workflow 4: Unclassified Emerging Zones Discovery
Scans `raw_text` for street addresses, avenues, and neighborhood names that are not yet part of any predefined zone set in `SafetySecurityGuard`:

```sql
SELECT 
  regexp_matches(raw_text, '(?:Av\.|calle|pasaje|sector|barrio) ([A-Za-z0-9\s]+),', 'g') as candidate_zone,
  count(*) as frequency
FROM public.trips
GROUP BY candidate_zone
HAVING count(*) >= 3
ORDER BY frequency DESC
LIMIT 20;
```

### Workflow 5: Daily $60 Goal Progress & Pacing
Audits the daily shift progress against the $60.00 USD net target:

```sql
WITH daily_stats AS (
  SELECT 
    created_at::date as shift_date,
    COUNT(*) as completed_count,
    ROUND(SUM(actual_pay)::numeric, 2) as gross_earned,
    -- Operating cost estimate (~$0.11/km)
    ROUND(SUM(estimated_distance_km * 0.1044)::numeric, 2) as estimated_costs,
    ROUND(SUM(actual_pay - (estimated_distance_km * 0.1044))::numeric, 2) as net_earned,
    ROUND(SUM(actual_duration_min)::numeric / 60.0, 1) as total_driving_hours
  FROM public.completed_trips
  GROUP BY shift_date
)
SELECT 
  shift_date,
  completed_count,
  gross_earned,
  estimated_costs,
  net_earned,
  total_driving_hours,
  ROUND((net_earned / NULLIF(total_driving_hours, 0))::numeric, 2) as actual_hourly_rate,
  ROUND(60.00 - net_earned, 2) as remaining_to_goal,
  ROUND((net_earned / 60.00 * 100)::numeric, 1) as goal_progress_pct
FROM daily_stats
ORDER BY shift_date DESC
LIMIT 7;
```

### Workflow 6: Traffic Congestion & Speed Analysis
Identifies which sectors and hours suffer severe traffic bottlenecks (<16 km/h) or major delay deltas:

```sql
SELECT 
  id,
  created_at,
  fare,
  total_distance_km,
  total_duration_min,
  ROUND((total_distance_km / NULLIF(total_duration_min, 0) * 60)::numeric, 1) as avg_speed_kmh,
  hourly_rate,
  CASE 
    WHEN (total_distance_km / NULLIF(total_duration_min, 0) * 60) < 16.0 THEN '🔴 CONGESTIÓN SEVERA'
    WHEN (total_distance_km / NULLIF(total_duration_min, 0) * 60) < 25.0 THEN '🟠 TRÁFICO MODERADO'
    ELSE '🟢 FLUIDO'
  END as traffic_status,
  substring(raw_text from 'Viaje: [^\n]+') as route_info
FROM public.trips
ORDER BY avg_speed_kmh ASC
LIMIT 15;
```

### Workflow 7: Time-of-Day Zone Dynamics (Zonas por Horarios)
Groups performance metrics into 4 operational time bands in Quito:

```sql
SELECT 
  CASE 
    WHEN EXTRACT(HOUR FROM created_at AT TIME ZONE 'UTC' - INTERVAL '5 hour') BETWEEN 6 AND 9 THEN '1. Mañana Pico (06:00-09:59)'
    WHEN EXTRACT(HOUR FROM created_at AT TIME ZONE 'UTC' - INTERVAL '5 hour') BETWEEN 10 AND 13 THEN '2. Almuerzo / Media Mañana (10:00-13:59)'
    WHEN EXTRACT(HOUR FROM created_at AT TIME ZONE 'UTC' - INTERVAL '5 hour') BETWEEN 14 AND 18 THEN '3. Tarde Pico (14:00-18:59)'
    WHEN EXTRACT(HOUR FROM created_at AT TIME ZONE 'UTC' - INTERVAL '5 hour') BETWEEN 19 AND 23 THEN '4. Noche Comercial / Bares (19:00-23:59)'
    ELSE '5. Madrugada (00:00-05:59)'
  END as time_band,
  COUNT(*) as total_offers,
  ROUND(AVG(fare)::numeric, 2) as avg_fare,
  ROUND(AVG(total_distance_km)::numeric, 2) as avg_km,
  ROUND(AVG(net_rate_per_km)::numeric, 3) as avg_net_per_km,
  ROUND(AVG(hourly_rate)::numeric, 2) as avg_hourly_rate,
  ROUND(AVG(total_distance_km / NULLIF(total_duration_min, 0) * 60)::numeric, 1) as avg_speed_kmh
FROM public.trips
GROUP BY time_band
ORDER BY time_band ASC;
```

### Workflow 8: Dead Waiting Zones & Idle Time Analysis (Trampas de Espera Muerta)
Audits the idle waiting gap (minutes elapsed between finishing a ride and starting the next one) by sector and dropoff hour:

```sql
WITH trip_gaps AS (
  SELECT 
    id,
    completed_at,
    offer_raw_text,
    EXTRACT(HOUR FROM completed_at AT TIME ZONE 'UTC' - INTERVAL '5 hour') as dropoff_hour,
    LEAD(started_at) OVER (ORDER BY completed_at ASC) as next_trip_started_at,
    ROUND(EXTRACT(EPOCH FROM (LEAD(started_at) OVER (ORDER BY completed_at ASC) - completed_at)) / 60.0, 1) as idle_wait_minutes
  FROM public.completed_trips
  WHERE completed_at IS NOT NULL
)
SELECT 
  dropoff_hour,
  COUNT(*) as trips_dropped_off,
  ROUND(AVG(idle_wait_minutes)::numeric, 1) as avg_idle_wait_min,
  MAX(idle_wait_minutes) as max_idle_wait_min,
  substring(offer_raw_text from 'Viaje: [^\n]+') as sample_destination
FROM trip_gaps
WHERE idle_wait_minutes IS NOT NULL AND idle_wait_minutes <= 120
GROUP BY dropoff_hour, sample_destination
HAVING AVG(idle_wait_minutes) >= 20.0
ORDER BY avg_idle_wait_min DESC
LIMIT 10;
```

### Workflow 9: Connector / Bailout Rides Telemetry (Viajes Conectores hacia Zona Verde)
Identifies rides originating in peripheral/secondary zones (Sur, Valles) whose destination drops the driver directly into high-yield commercial core zones (La Carolina, Iñaquito, La Floresta, etc.):

```sql
SELECT 
  id,
  created_at,
  fare,
  total_distance_km,
  total_duration_min,
  net_rate_per_km,
  hourly_rate,
  category,
  CASE 
    WHEN net_profit > 0 AND total_distance_km <= 10.0 THEN '🟢 CONECTOR VIABLE (Paga nafta y reposiciona)'
    WHEN net_profit > 0 THEN '🟠 CONECTOR LARGO (Evaluar tráfico antes de aceptar)'
    ELSE '🔴 FALSO CONECTOR (Costo supera a la tarifa)'
  END as connector_viability,
  substring(raw_text from 'Viaje: [^\n]+') as route_info
FROM public.trips
WHERE (LOWER(raw_text) LIKE '%quitumbe%' OR LOWER(raw_text) LIKE '%chillogallo%' OR LOWER(raw_text) LIKE '%solanda%' OR LOWER(raw_text) LIKE '%guamani%')
  AND (LOWER(raw_text) LIKE '%carolina%' OR LOWER(raw_text) LIKE '%inaquito%' OR LOWER(raw_text) LIKE '%floresta%' OR LOWER(raw_text) LIKE '%mariscal%' OR LOWER(raw_text) LIKE '%batan%')
ORDER BY created_at DESC
LIMIT 15;
```

### Workflow 10: Rejection Funnel & Failure Breakdown (Embudo de Descarte)
Audits why trip offers fail profitability and safety expectations:

```sql
SELECT 
  COUNT(*) as total_offers,
  ROUND(COUNT(*) FILTER (WHERE net_rate_per_km < 0.35)::numeric / NULLIF(COUNT(*), 0) * 100, 1) as pct_fail_low_km,
  ROUND(COUNT(*) FILTER (WHERE hourly_rate < 8.0)::numeric / NULLIF(COUNT(*), 0) * 100, 1) as pct_fail_low_hourly,
  ROUND(COUNT(*) FILTER (WHERE pickup_duration_min >= 8 OR (pickup_distance_km > 0 AND pickup_distance_km / NULLIF(total_distance_km, 0) >= 0.35))::numeric / NULLIF(COUNT(*), 0) * 100, 1) as pct_fail_long_pickup,
  ROUND(COUNT(*) FILTER (WHERE LOWER(raw_text) ~ '(solanda baja|chillogallo alto|san martin|la argelia|guamani|la ecuatoriana|carcelen bajo|la libertad)')::numeric / NULLIF(COUNT(*), 0) * 100, 1) as pct_fail_danger_zone,
  ROUND(COUNT(*) FILTER (WHERE LOWER(raw_text) ~ '(efectivo|cash)')::numeric / NULLIF(COUNT(*), 0) * 100, 1) as pct_fail_cash
FROM public.trips;
```

### Workflow 11: Sector Idle Waiting Heatmap (Barrios Rápidos vs Agujeros Negros)
Ranks dropoff destinations by average minutes spent waiting for the next ride:

```sql
WITH trip_gaps AS (
  SELECT 
    id,
    completed_at,
    substring(offer_raw_text from 'Viaje: [^\n]+') as dropoff_loc,
    ROUND(EXTRACT(EPOCH FROM (LEAD(started_at) OVER (ORDER BY completed_at ASC) - completed_at)) / 60.0, 1) as gap_min
  FROM public.completed_trips
  WHERE completed_at IS NOT NULL AND started_at IS NOT NULL
)
SELECT 
  COALESCE(dropoff_loc, 'Destino no especificado') as dropoff_destination,
  COUNT(*) as times_dropped_off,
  ROUND(AVG(gap_min)::numeric, 1) as avg_wait_min,
  CASE 
    WHEN AVG(gap_min) <= 5.0 THEN '🟢 REENGANCHE INMEDIATO (<5m)'
    WHEN AVG(gap_min) <= 15.0 THEN '🟠 ESPERA MODERADA (5-15m)'
    ELSE '🔴 AGUJERO NEGRO (>15m)'
  END as sector_idle_rating
FROM trip_gaps
WHERE gap_min >= 0 AND gap_min <= 90
GROUP BY dropoff_loc
HAVING COUNT(*) >= 2
ORDER BY avg_wait_min DESC
LIMIT 12;
```

### Workflow 12: Fleet Shift Utilization Ratio (Eficiencia P3 vs P1)
Measures the percentage of shift time spent actively earning with a passenger on board (P3) versus burning idle time (P1):

```sql
WITH ordered_trips AS (
  SELECT 
    created_at::date as shift_date,
    actual_duration_min as p3_paid_min,
    ROUND(EXTRACT(EPOCH FROM (LEAD(started_at) OVER (ORDER BY completed_at ASC) - completed_at)) / 60.0, 1) as p1_wait_min
  FROM public.completed_trips
  WHERE completed_at IS NOT NULL AND started_at IS NOT NULL
)
SELECT 
  shift_date,
  SUM(p3_paid_min) as total_p3_paid_minutes,
  ROUND(SUM(CASE WHEN p1_wait_min >= 0 AND p1_wait_min <= 90 THEN p1_wait_min ELSE 0 END)::numeric, 1) as total_p1_idle_minutes,
  ROUND((SUM(p3_paid_min)::numeric / NULLIF(SUM(p3_paid_min) + SUM(CASE WHEN p1_wait_min >= 0 AND p1_wait_min <= 90 THEN p1_wait_min ELSE 0 END), 0) * 100), 1) as shift_utilization_pct,
  CASE 
    WHEN (SUM(p3_paid_min)::numeric / NULLIF(SUM(p3_paid_min) + SUM(CASE WHEN p1_wait_min >= 0 AND p1_wait_min <= 90 THEN p1_wait_min ELSE 0 END), 0) * 100) >= 65.0 THEN '🟢 ALTA EFICIENCIA'
    WHEN (SUM(p3_paid_min)::numeric / NULLIF(SUM(p3_paid_min) + SUM(CASE WHEN p1_wait_min >= 0 AND p1_wait_min <= 90 THEN p1_wait_min ELSE 0 END), 0) * 100) >= 45.0 THEN '🟠 EFICIENCIA MEDIA'
    ELSE '🔴 PÉRDIDA POR TIEMPO MUERTO'
  END as shift_rating
FROM ordered_trips
GROUP BY shift_date
ORDER BY shift_date DESC
LIMIT 7;
```

### Workflow 13: Lost Opportunity Cost Calculator by Sector (Lucro Cesante)
Quantifies financial loss caused by idling in unproductive sectors, calculated against a baseline goal of $10.00/hour ($60 in 6 hours):

```sql
WITH trip_gaps AS (
  SELECT 
    substring(offer_raw_text from 'Viaje: [^\n]+') as dropoff_loc,
    ROUND(EXTRACT(EPOCH FROM (LEAD(started_at) OVER (ORDER BY completed_at ASC) - completed_at)) / 60.0, 1) as gap_min
  FROM public.completed_trips
  WHERE completed_at IS NOT NULL AND started_at IS NOT NULL
)
SELECT 
  COALESCE(dropoff_loc, 'Destino no especificado') as dropoff_destination,
  COUNT(*) as occurrences,
  ROUND(SUM(gap_min)::numeric, 1) as total_idle_minutes_lost,
  -- At $10/h target velocity ($0.1667/min)
  ROUND((SUM(gap_min) * (10.0 / 60.0))::numeric, 2) as lost_opportunity_dollars
FROM trip_gaps
WHERE gap_min >= 0 AND gap_min <= 90
GROUP BY dropoff_loc
HAVING SUM(gap_min) >= 30
ORDER BY lost_opportunity_dollars DESC
LIMIT 10;
```

---

## 3. Zone Calibration Decision Matrix

When analyzing shift data, apply this matrix to recommend zone promotions or demotions:

| Empirical Observation | Diagnostic | Action in `SafetySecurityGuard.kt` |
| :--- | :--- | :--- |
| **Net rate >= $0.50/km, hourly >= $12/h, pickup < 5 min** | High-density urban demand, immediate re-matching | Ensure zone is in `DEFAULT_QUITO_GOOD_ZONES` (Green 🟢). |
| **Distance > 14 km, net rate < $0.25/km, 0 return trips** | Valley deadhead trap (empty return burns all profits) | Ensure zone is in `DEFAULT_QUITO_NO_RETURN_ZONES` (Orange 🟠). |
| **High crime incident or extreme topography (>18% grade)** | Physical danger or severe mechanical clutch/brake strain | Add to `DEFAULT_QUITO_DANGER_ZONES` (Red 🔴) or `DEFAULT_QUITO_MOUNTAIN_ZONES` (⛰️). |
| **High volume (30+ offers), safe avenue, but currently locked** | Overly broad blanket danger zone | Demote to `DEFAULT_QUITO_RESIDENTIAL_ZONES` (Orange 🟠) and only keep specific dangerous subsectors in Red. |
| **Nighttime (22:00-05:00) bar/nightlife zones (Foch, Mariscal, San Roque)** | Alcohol alteration, muggings, or high risk | Demote or enforce strict cash rejection + rating >= 4.90★. |
| **Connector Ride from South/Periphery towards Hipercentro** | Free repositioning into primary money quadrant | Treat as viable bailout if net profit > 0 (covers fuel/wear at $3.21/gal). |

---

## 4. Daily Optimization Cadence

1. **Shift End / Morning Review**:
   - Run Workflow 1 to compute total earnings and acceptance rate.
   - Run Workflow 2 to see the top 5 highest-yield and top 5 lowest-yield sectors.
2. **Weekly Calibration**:
   - Run Workflow 4 to catch newly developed housing projects, hospitals, or commercial centers appearing in Quito OCR telemetry.
   - Adjust `DEFAULT_QUITO_GOOD_ZONES`, `DEFAULT_QUITO_RESIDENTIAL_ZONES`, and `DEFAULT_QUITO_DANGER_ZONES` in `SafetySecurityGuard.kt`.
   - Update tests in `SafetySecurityGuardTest.kt` and run `./gradlew testDebugUnitTest`.
