# Feature: Driver Analytics, Zone Profit Ranking and Realistic Profit Calibrator

## Specs
S1: Bottom Navigation Item `nav_analytics` with chart icon (📊) in `bottom_nav_menu.xml`.
S2: Analytics tab UI (`scrollTabAnalytics`) in `activity_main.xml` with 3 sections:
    - 📍 Top Zonas (Ranking de rentabilidad por barrios de Quito con $/km, tiempos y semáforo).
    - ⚖️ Auditoría de Decisiones (Aciertos vs errores de selección cruzando ofertas vs viajes completados).
    - ⚙️ Calibrador Realista (Cálculo empírico de parámetros óptimos para Modo Rendimiento basado en el percentil real de ofertas capturadas).
S3: Domain Analytics Engines:
    - `ZoneProfitAnalytics`: Agrupa y clasifica zonas de Quito por tarifa $/km real, velocidad y volumen.
    - `TripDecisionAuditor`: Audita viajes completados identificando carreras de alto rendimiento vs trampas de tráfico.
    - `RealisticParametersCalibrator`: Calcula el umbral de precio $/km y recogida óptimo sin asfixiar la oferta de viajes.
S4: 1-Tap button to apply calibrated settings directly to `Modo Rendimiento`.
S5: Comprehensive TDD unit tests in `ZoneProfitAnalyticsTest.kt`, `TripDecisionAuditorTest.kt`, and `RealisticParametersCalibratorTest.kt`.

## Tasks
- [ ] Task 1: Create domain analytical engines (`ZoneProfitAnalytics.kt`, `TripDecisionAuditor.kt`, `RealisticParametersCalibrator.kt`) with TDD unit tests.
- [ ] Task 2: Create vector icon `ic_chart_analytics.xml` and add `nav_analytics` to `bottom_nav_menu.xml`.
- [ ] Task 3: Build `scrollTabAnalytics` layout in `activity_main.xml` with the 3 analytical sections and realistic recommendation card.
- [ ] Task 4: Wire controller logic in `MainActivity.kt` with live data binding and 1-tap parameter application.
- [ ] Task 5: Run full test suite (`testDebugUnitTest`), compile debug APK, and publish to GitHub Releases via `github-apk-release`.

## Log
L1: Verbatim user request: "ok ahora quiero que me crees una nueva session que tenga el icono de un grafici, que va a tener aqui, ya tenemos un historial de viajes, puedes revisarla, vamos hacee una planeacion para analisas eso viajes 1 para ver que zonas es la mas rentable y hay qie hacwe un top de zonas top 100, 2 biscar la forma de analisas esos viajes para ver si se escogieron bien o se tomo mala desisines, 3 ajustar los valor3s pr3determinas para mejorae las ganancias son 3 seccion, dsme recomendaciones y dime si lo wntendistw... pero el 3 ti3nw quw se realista de acuerod a los viajes que se han ofertado y de lo demas dsle"
