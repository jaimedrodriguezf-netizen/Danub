# Feature: Independent Rendimiento Metric Colors for Pickup, Rate, and Hourly Chips

## Specs
- **S1 (Individual Rendimiento Colors on Line 2 Chips)**:
  Instead of painting the entire second line with one global category color (which made pickup red even when it was 0.3k 1m), split Line 2 into 3 distinct horizontal chips side-by-side, each carrying its exact Rendimiento mode color:
  1. **Chip Recogida** (`0.3k 1m`):
     - 🟢 `#10B981` (Emerald) if `pDist <= maxPickupKm && pMin <= 5`
     - 🟠 `#F59E0B` (Amber) if `pDist <= maxPickupKm * 1.3 || pMin <= 8`
     - 🔴 `#EF4444` (Red) if further
  2. **Chip Tarifa por KM** (`$0.33/km`):
     - 🟢 `#10B981` if `grossPerKm >= targetPrice`
     - 🟠 `#F59E0B` if `grossPerKm >= targetPrice * 0.85`
     - 🔴 `#EF4444` if below
  3. **Chip Tarifa por Hora** (`$3.94/h`):
     - 🟢 `#10B981` if `hourly >= targetHourly`
     - 🟠 `#F59E0B` if `hourly >= targetHourly * 0.80`
     - 🔴 `#EF4444` if below
- **S2 (Preserve Card Border & Zone Pill)**:
  - Card border takes overall category verdict color (Green, Cyan, Amber, Red).
  - Line 1 Zone Pill takes destination zone color (Red for danger, Amber for residential/no-return, Green for commercial).
- **S3 (Verification & Build)**:
  Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Update `CardBorderOverlay.kt` to compute individual Rendimiento colors and render Line 2 as 3 horizontal side-by-side chips (S1, S2).
- [x] Task 2: Pass cost config / target thresholds to `CardBorderOverlay` from `OverlayManager.kt` (S1).
- [x] Task 3: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S3).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.178 (Build 179)` in `dist/danub.apk`.
- Independent Rendimiento Colors: Line 2 renders 3 separate chips (`[ Recogida ]   [ $/km ]   [ $/h ]`). If pickup is close (e.g. 0.3k 1m), it is green even if the trip fare is low; each metric reflects its exact Rendimiento threshold instead of painting everything in uniform red.
- Clean Layout: Chips are horizontally centered right on the top edge of the card, with Line 1 (Zone) directly above them.

## Log
- L1: User reported: "ok tambien te envie un reporte veo que los colores no se estan respetando el tiempo de r3cogids debeia no tiwne los colores asiganos todo ssle em rojo revisa"
