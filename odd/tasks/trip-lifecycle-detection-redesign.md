# Feature: Rediseño del ciclo de viaje (detección de inicio y fin)

- Objective: Reemplazar los umbrales y heurísticas frágiles de inicio/fin de viaje por señales explícitas, consistentes entre accesibilidad y OCR, sin registrar viajes fantasma ni perder cierres reales.
- Branch: `fix/trip-lifecycle-redesign`
- Test runner: `./gradlew testDebugUnitTest`

## Specs

- S1: El cierre de viaje debe ocurrir por **pantalla explícita de finalización/calificación** o, como respaldo, por un retorno **sostenido** a la pantalla en línea de Uber con una oferta aceptada associada. Un solo frame transitorio de `EN LÍNEA`/`BUSCANDO` no cierra el viaje.
- S2: Perder conexión / pantalla `DESCONECTADO` durante un viaje en curso no debe cerrar ni registrar el viaje.
- S3: Un viaje en curso sin oferta aceptada no debe generar registros fantasma (`estimated_pay=0`, `UNKNOWN`, raw vacío) al volver a `EN LÍNEA`; se descarta la observación y se limpia el estado.
- S4: Los marcadores de finalización deben cubrir las variantes reales de Uber (`¿Cómo calificarías al usuario?`, `Calificar usuario`, `Calificar pasajero`, resumen/cierre de viaje, cobro al usuario) sin marcar como completado el botón `Deslizar para completar viaje`.
- S5: El servicio de accesibilidad debe registrar la oferta aceptada en el mismo flujo del state machine también cuando la oferta llega por notificación; el flujo OCR debe capturar pantalla completa durante un viaje en curso (no recortar el 42% superior) para detectar la pantalla de fin de viaje.
- S6: La máquina de estados debe ser segura ante llamadas concurrentes desde OCR y accesibilidad; las pruebas existentes se actualizan para reflejar las nuevas reglas y se agregan pruebas de regresión para los casos anteriores.

## Tasks

- T1 [S1-S3,S6] Rediseñar `UberTripStateMachine`: cierre explícito, respaldo en línea con persistencia, ignorar offline en viaje, descartar viajes sin oferta, métodos sincronizados. Tests en `UberTripStateMachineTest`.
- T2 [S4,S5] Unificar/ampliar marcadores en `OcrScreenClassifier` y usar sus flags en `UberAccessibilityService`; publicar oferta de notificación en el flujo de viaje; adaptar ROI OCR durante viaje. Tests en `ScreenOcrClassificationTest`.
- T3 [S6] Correr suite completa, revisar feedbacks/calificaciones recientes antes de liberar y publicar si corresponde.

## Log

- L1 (2026-12-17, user): "claro hazlo y también Haz una planificación para arreglar el Bueno eso es lo que estás haciendo No también arreglar el flujo de detección de los viajes Entonces si tienes una mejor opción hazlo"
- L2 (2026-12-17, REA): La app de referencia DrvBot (`scratch/app-uber-v6.apk`, `com.xvvr.ahorrobateriapro`, DrvBot Uber v1.4 build 6) no implementa detección de inicio/fin de viaje: solo detecta ofertas con accesibilidad + `takeScreenshot`, pinta borde y opcionalmente acepta. No hay clases, strings ni persistencia de ciclo de viaje que copiar.
- L3 (evidencia BD 2026-12-15): 14 viajes completados privados, 7 con `actual_duration_min <= 1`, 6 con `estimated_pay=0`/raw vacío; varios cerrados 2-4s tras iniciar. Feedback OCR no contiene capturas actuales de pantalla de fin de viaje (solo un reporte viejo de septiembre con `¿Cómo calificarías al usuario?`).
- L4 (2026-12-17, implementación): `UberTripStateMachine` sincronizada; cierre explícito también desde oferta aceptada si se perdió el marcador de viaje en curso; retorno a `EN LÍNEA` solo cierra con persistencia de 10 s y oferta asociada; `DESCONECTADO` en viaje no cierra; viajes sin oferta no generan registros fantasma; marcadores ampliados (`¿Cómo calificarías al usuario?`, `Calificar usuario/pasajero`, `Viaje terminado`, `Finalizaste el viaje`); notificaciones de oferta publican la oferta al flujo de viaje; OCR usa pantalla completa durante viaje en curso; `2 destinos` agregado a paradas del historial. Suite: 593 tests OK, 0 fallos.
- L5 (2026-12-17, feedback revisado): reporte 39c65523 (oferta $8.83 con `2 destinos`, 19.2 km, 60 min, POOR) cálculo correcto → `not_a_bug`; reporte 68a97cc8 lectura OCR de tarifa $5.69 como $5.62, métricas correctas y veredicto POOR sin cambio → `confirmed_bug` abierto.
- L6 (2026-12-17, modo diagnóstico): agregada tabla `trip_lifecycle_diagnostics` (insert-only para clientes) y `TripLifecycleDiagnostics`: sube snippets deduplicados (máx 600 caracteres) en pantallas de finalización, transiciones de estado, pantallas desconocidas durante viaje y cierre de viaje, desde OCR, accesibilidad y notificaciones. Incluye logs locales `TRIP_DIAG`. Suite: 593 tests OK.
