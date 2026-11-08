# Feature: Dual-Thumb RangeSliders for Low/Medium/High Semaphores

## Specs
- **S1 (RangeSliders in UI)**: In `activity_main.xml`, replace single-thumb `SeekBar` with Material `RangeSlider` for:
  1. `sliderRendimientoPrice`: 2 thumbs ($0.25 to $1.00, defaults: $0.38 and $0.50).
  2. `sliderRendimientoHourly`: 2 thumbs ($3.00 to $15.00, defaults: $5.50 and $8.00).
  3. `sliderRendimientoPickup`: 2 thumbs (0.5km to 5.0km, defaults: 2.0km and 3.5km).
- **S2 (Dual-Threshold Persistence in MainActivity)**:
  Store pairs in `SharedPreferences`:
  - `KEY_RENDIMIENTO_PRICE_MIN` ($/km min) and `KEY_RENDIMIENTO_PRICE_OBJECTIVE` ($/km target).
  - `KEY_RENDIMIENTO_HOURLY_MIN` ($/h min) and `KEY_RENDIMIENTO_MIN_HOURLY` ($/h target).
  - `KEY_RENDIMIENTO_PICKUP_GREEN` (pickup near km) and `KEY_RENDIMIENTO_MAX_PICKUP` (pickup max km).
  Update header labels live: `🔴 < $0.38 · 🟠 $0.38-$0.50 · 🟢 > $0.50`.
- **S3 (CardBorderOverlay Color Resolution)**:
  In `CardBorderOverlay.kt`:
  Evaluate each chip color strictly against the configured min/target thumb values:
  - Below Thumb 1: 🔴 Rojo (Bajo).
  - Between Thumb 1 & Thumb 2: 🟠 Ámbar (Medio).
  - Above Thumb 2: 🟢 Verde (Alto).
- **S4 (Verification & Build)**:
  Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Update `activity_main.xml` to replace SeekBars with Material `RangeSlider` components (S1).
- [x] Task 2: Implement RangeSlider listeners and dual-threshold persistence in `MainActivity.kt` (S2).
- [x] Task 3: Update `CardBorderOverlay.kt` to bind chip colors directly to the dual-thumb thresholds (S3).
- [x] Task 4: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.180 (Build 181)` in `dist/danub.apk`.
- RangeSliders: `activity_main.xml` now features Material `RangeSlider` with two draggable thumbs for Tarifa ($/km), Ritmo Horario ($/h), and Recogida (km).
- Zero Hardcoding: `CardBorderOverlay` chips are colored (Red below Thumb 1, Amber between Thumb 1 and Thumb 2, Green above Thumb 2) strictly matching the driver's custom slider positions.

## Log
- L1: User requested: "ok los controles som tipo volumen? sepuede agregar que sea el mismo control pero 3n v3z de subir uno sean 2 para determinar el nivel bajo meio y alto ? haz una planeaciom ara ver si me entendiste" and "si me gusta hazlo"
