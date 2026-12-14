-- ============================================================
-- Endurecimiento RLS para el proyecto Supabase lcvohyzphbatzzcokcsc
--
-- IMPORTANTE: este proyecto lo comparten la app Danub y una app de
-- inDrive. El cliente de Danub usa SOLO la anon key embebida en el APK
-- y NO tiene autenticacion de usuario. Por eso:
--
--   * NO se pueden cerrar los SELECT: la app lee con la anon key
--     (fetchTrips, fetchCompletedTrips) y dejaria de funcionar.
--   * NO se puede cerrar el UPDATE de driver_shifts: recordDriverShift
--     hace un UPSERT (on_conflict=date,device_info).
--   * NO conviene poner los buckets en privado: el flujo de triage
--     descarga las capturas con la URL publica almacenada.
--
-- Lo que SI se puede hacer sin romper nada es validar lo que se
-- INSERTA, para que la anon key no sirva como escritura arbitraria
-- en las tablas de telemetria.
--
-- Aislamiento real por conductor requiere autenticacion (sign-in
-- anonimo de Supabase o device identity) + politicas por auth.uid().
-- Eso es una decision de producto, no una migracion de SQL.
--
-- Ejecutar en el SQL Editor. Idempotente.
-- ============================================================

-- ------------------------------------------------------------
-- 1. trips: el INSERT existente acepta cualquier fila
-- ------------------------------------------------------------
DROP POLICY IF EXISTS "Allow anon insert" ON public.trips;
CREATE POLICY "Allow anon insert" ON public.trips
    FOR INSERT
    WITH CHECK (
        coalesce(fare, 0) >= 0
        AND coalesce(total_distance_km, 0) >= 0
        AND coalesce(total_duration_min, 0) >= 0
        AND coalesce("timestamp", 0) > 0
    );

-- ------------------------------------------------------------
-- 2. completed_trips
-- ------------------------------------------------------------
DROP POLICY IF EXISTS "Allow anon insert on completed_trips" ON public.completed_trips;
CREATE POLICY "Allow anon insert on completed_trips" ON public.completed_trips
    FOR INSERT
    WITH CHECK (
        coalesce(estimated_pay, 0) >= 0
        AND coalesce(actual_pay, 0) >= 0
        AND coalesce(estimated_distance_km, 0) >= 0
        AND coalesce(estimated_duration_min, 0) >= 0
        AND coalesce(actual_duration_min, 0) >= 0
    );

-- ------------------------------------------------------------
-- 3. driver_shifts (upsert: necesita INSERT y UPDATE)
-- ------------------------------------------------------------
DROP POLICY IF EXISTS "Allow anon insert on driver_shifts" ON public.driver_shifts;
CREATE POLICY "Allow anon insert on driver_shifts" ON public.driver_shifts
    FOR INSERT
    WITH CHECK (
        coalesce(initial_odometer_km, 0) >= 0
        AND coalesce(fuel_expense_cash, 0) >= 0
    );

DROP POLICY IF EXISTS "Allow anon update on driver_shifts" ON public.driver_shifts;
CREATE POLICY "Allow anon update on driver_shifts" ON public.driver_shifts
    FOR UPDATE
    USING (true)
    WITH CHECK (
        coalesce(initial_odometer_km, 0) >= 0
        AND coalesce(fuel_expense_cash, 0) >= 0
    );

-- ------------------------------------------------------------
-- 4. feedback_reports: solo INSERT (ya correcto), se acota el tamano
-- ------------------------------------------------------------
DROP POLICY IF EXISTS "Allow public insert to feedback_reports" ON public.feedback_reports;
CREATE POLICY "Allow public insert to feedback_reports" ON public.feedback_reports
    FOR INSERT
    WITH CHECK (length(coalesce(driver_notes, '')) <= 2000);

-- ------------------------------------------------------------
-- 5. NO TOCAR (compartido con la app de inDrive):
--    indrive_feedback_reports, indrive_settings, indrive_trips,
--    indrive_screenshots, safety_zones
-- ------------------------------------------------------------

-- ------------------------------------------------------------
-- Verificacion: las 4 policies de INSERT deben mostrar un WITH CHECK
-- distinto de "true".
-- ------------------------------------------------------------
SELECT tablename, policyname, cmd, coalesce(with_check, '-') AS with_check
  FROM pg_policies
 WHERE schemaname = 'public'
   AND cmd IN ('INSERT', 'UPDATE')
 ORDER BY tablename;
