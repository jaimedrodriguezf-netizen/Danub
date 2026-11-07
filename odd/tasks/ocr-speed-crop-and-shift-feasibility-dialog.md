# Feature: OCR Speed Optimization with BottomSheet Crop & Shift Feasibility Dialog

## Specs
- **S1 (OCR Speed & BottomSheet Crop)**: Restrict OCR capture processing to the lower 58% of the screen (topCropRatio = 0.42f) matching DrvBot's proven pattern (`screenHeight * 0.42d`), completely eliminating map street noise, reducing ML Kit inference latency from ~600ms to <100ms, and anchoring CardBorderOverlay strictly to the offer bottomsheet (`primary_touch_area` bounds).
- **S2 (Shift Feasibility Dialog on Bot Activation)**: When activating the bot in `MainActivity` ("▶ INICIAR" or assistant chip), show a clean dialog reminding the user to optionally input:
  1. Kilometraje actual (odómetro inicial en km).
  2. Gasto de gasolina en efectivo ($ USD).
  Include "Iniciar Turno" and "Omitir" buttons so the driver is never blocked if in a hurry.
- **S3 (Local & Cloud Persistence)**: Store shift odometer and fuel expenses in `SharedPreferences`, show the status in the Turno tab, and sync the record to Supabase table `driver_shifts` for the feasibility study.
- **S4 (Verification & Build)**: Run unit test suite `./gradlew testDebugUnitTest` ensuring 0 regressions and assemble APK.

## Tasks
- [x] Task 1: Update `ScreenRoiCalculator.kt` and `ScreenOcrService.kt` with 42% top-crop ROI, map noise rejection, and authoritative accessibility bounds anchoring (S1).
- [x] Task 2: Implement `driver_shifts` table in Supabase via migration and add `recordDriverShift` to `SupabaseClient.kt` (S3).
- [x] Task 3: Build the Shift Feasibility Dialog and bind start flow in `MainActivity.kt`, storing in `SharedPreferences` and syncing to Supabase (S2, S3).
- [x] Task 4: Run unit tests `./gradlew testDebugUnitTest`, verify 0 regressions, and assemble `dist/danub.apk` (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.170 (Build 171)` in `dist/danub.apk`.
- Supabase: Table `driver_shifts` created with RLS policies and `recordDriverShift` API wired.
- OCR Latency: 42% top crop applied in `ScreenRoiCalculator` (mirroring DrvBot `0.42d`), completely ignoring top map text and anchoring CardBorderOverlay strictly to `primary_touch_area`.

## Log
- L1: User requested: "ok dale, ademas quiero que acada vez que se active el bot el cliemte activee salga la opcion de agrega kilometraje y cuando en efextivo de gasolina revuerda es opcional asi recordamos al usuaeuos realizar sus datos para hacer un estudio de factibilidad"
