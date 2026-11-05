# Feature: OCR Discrepancy, Distance Parsing and State Persistence Fixes

Corrección de errores críticos de parseo OCR en la línea de resumen de ofertas, restauración de la persistencia de estados y viajes completados en Supabase, e instrumentación de telemetría de doble lectura para auditoría de lecturas malas.

## Specs

- **S1**: Corregir `OfferTextParser.kt` para que la distancia de la línea de resumen (`uberSummaryLineRegex`) sea sanitizada y contrastada contra la suma de los tramos inferiores (`pickupDistance + tripDistance`). Si el OCR pierde el punto decimal (ej. `78 km` vs `2.4 km + 5.4 km = 7.8 km`, o `71 km` vs `7.1 km`), corregir automáticamente la distancia a `7.8 km` antes de ejecutar el sanity check de tarifas, evitando que se sobreescriba la tarifa real con multiplicaciones infladas (`78 * 0.51 = $39.78`).
- **S2**: Añadir tests de regresión TDD en `OfferTextParserTest.kt` y `RealWorldOfferSimulationTest.kt` utilizando exactamente los casos reales extraídos de `feedback_reports` (`ce2f1e0c`, `459e3105`, `3b789fc0`, `dbbed838`, `ced5abc5`, `5fae3b66`, `53e53bfa`).
- **S3**: Reactivar la persistencia de estados y viajes completados: reconectar `UberTripStateMachine` (`onTripCompleted` y `onStateChanged`) con un payload directo y liviano hacia Supabase (`completed_trips`), asegurando que los viajes completados y los cambios de estado se guarden de forma confiable.
- **S4**: Instrumentar registro de discrepancias de doble lectura en `OfferStabilizer.kt` y `ScreenOcrService.kt`: cuando se detecte `StabilizationResult.Discrepancy`, emitir telemetría diagnóstica para auditar lecturas conflictivas y malas.
- **S5**: Triaje y resolución de los 16 reportes de feedback pendientes en Supabase, verificación del 100% de la suite de tests unitarios y compilación del APK.

## Tasks

- [x] T1 (S1, S2): Corregir parseo de distancias y tarifa en `OfferTextParser.kt` con validación cruzada tramos vs resumen y agregar tests unitarios de regresión. | Route: inline | Commit: verified
- [x] T2 (S3): Reactivar persistencia de viajes completados y estados del chofer hacia Supabase en `ScreenOcrService.kt` y `SupabaseClient.kt`. | Route: inline | Commit: verified
- [x] T3 (S4): Instrumentar telemetría de doble lectura/discrepancias en `OfferStabilizer.kt` hacia Supabase para auditar lecturas fallidas. | Route: inline | Commit: verified
- [x] T4 (S5): Actualizar estado de reportes en Supabase, ejecutar suite completa de tests (`./gradlew testDebugUnitTest`) y verificar compilación de APK. | Route: inline | Commit: verified

## Log

- L1: User request: "vamos a relizar ajustes para eso vamos a relizar estudios de datos, si recuerdas tebemos doble lectura de ocr para ver si hay lecturas malas, tenemos el feedback del usuario y tenemos los estados tanbien te dije que los guardes revisa esos aspectos en busca de bugs y me ibformas"
- L2: User confirmation: "vomo todos ubo por uno"
- L3: All 4 tasks completed. 227/227 unit tests passing. 16 feedback reports triaged and updated in Supabase. APK assembled v1.0.160 (Build 161).
