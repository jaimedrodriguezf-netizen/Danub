-- ============================================================
-- Endurecimiento de RLS para Uber Profit Analyzer (Danub)
-- Ejecutar en el SQL Editor de Supabase DESPUES de supabase_schema.sql
--
-- Contexto: la app usa SOLO la anon key embebida en el APK, sin login.
-- Una anon key es publica por definicion: cualquiera la extrae del APK.
-- Por lo tanto, ninguna tabla puede permitir SELECT ni UPDATE/DELETE a anon:
-- el cliente unicamente INSERTA telemetria. La lectura queda para el
-- service_role (dashboard / MCP de triage).
-- ============================================================

-- ------------------------------------------------------------
-- 1. public.trips: quitar lectura publica y validar lo insertado
-- ------------------------------------------------------------
ALTER TABLE public.trips ENABLE ROW LEVEL SECURITY;

-- Lectura abierta: eliminada. Sin esta policy, anon no puede leer nada.
DROP POLICY IF EXISTS "Allow anon read trips" ON public.trips;

-- Insercion: se mantiene el permiso de escritura (el cliente lo necesita)
-- pero se valida la forma de la fila en lugar de aceptar cualquier cosa.
DROP POLICY IF EXISTS "Allow anon insert trips" ON public.trips;
CREATE POLICY "anon insert trips validated" ON public.trips
    FOR INSERT
    WITH CHECK (
        fare >= 0
        AND total_distance_km >= 0
        AND total_duration_min >= 0
        AND "timestamp" > 0
    );

-- ------------------------------------------------------------
-- 2. Resto de tablas usadas por el cliente (si existen)
--    Se aplican solo si la tabla esta presente, para no romper la migracion.
-- ------------------------------------------------------------
DO $$
BEGIN
    -- completed_trips: el cliente solo inserta sincronizaciones de viajes.
    IF to_regclass('public.completed_trips') IS NOT NULL THEN
        EXECUTE 'ALTER TABLE public.completed_trips ENABLE ROW LEVEL SECURITY';
        EXECUTE 'DROP POLICY IF EXISTS "Allow anon read completed trips" ON public.completed_trips';
        EXECUTE 'DROP POLICY IF EXISTS "Allow anon insert completed trips" ON public.completed_trips';
        EXECUTE 'CREATE POLICY "anon insert completed trips validated" ON public.completed_trips
                 FOR INSERT WITH CHECK (actual_pay >= 0 AND estimated_pay >= 0)';
    END IF;

    -- feedback_reports: el cliente solo inserta reportes del conductor.
    IF to_regclass('public.feedback_reports') IS NOT NULL THEN
        EXECUTE 'ALTER TABLE public.feedback_reports ENABLE ROW LEVEL SECURITY';
        EXECUTE 'DROP POLICY IF EXISTS "Allow anon read feedback" ON public.feedback_reports';
        EXECUTE 'DROP POLICY IF EXISTS "Allow anon insert feedback" ON public.feedback_reports';
        EXECUTE 'CREATE POLICY "anon insert feedback validated" ON public.feedback_reports
                 FOR INSERT WITH CHECK (length(coalesce(driver_notes, '''')) <= 2000)';
    END IF;
END
$$;

-- ------------------------------------------------------------
-- 3. Bucket de screenshots: dejar de ser publico
--    El cliente pedia URLs /object/public/..., esas URLs dejan de servir.
--    Si necesitas mostrarlas, usa signed URLs desde el service_role.
--    Requiere que exista el bucket; si no, el WHERE no afecta nada.
-- ------------------------------------------------------------
UPDATE storage.buckets
   SET public = false
 WHERE id = 'feedback_screenshots';

-- ------------------------------------------------------------
-- 4. Verificacion posterior (debe devolver 0 filas para anon):
--    SELECT * FROM public.trips LIMIT 1;
-- ------------------------------------------------------------
