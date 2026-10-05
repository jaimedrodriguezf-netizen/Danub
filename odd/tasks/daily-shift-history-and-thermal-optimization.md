# Feature: Daily Shift History, Uber Total Discrepancy, and Solar Thermal Optimization

## Context
Driver requested:
1. Low battery and zero thermal load on the phone mounted in direct Quito sunlight (preventing phone overheating and throttling).
2. Extraction of Uber's daily total earnings from the accessibility view tree without continuous OCR.
3. In-app UI section in Danub (`MainActivity`) displaying today's shift summary: completed trips list, gross earnings, net profit towards the $60.00 USD/day goal, and discrepancy with Uber's reported total.
4. Local SQLite (Room) persistence for completed trips to ensure 100% offline instant loading and zero network polling.

## Tasks
- [x] Task 1: Optimize thermal and battery performance - increase idle scan interval when Accessibility Service is active in `ScreenOcrService.kt` and `OcrThrottlePolicy.kt`, and extract Uber's daily earnings total in `UberAccessibilityService.kt`.
- [x] Task 2: Create local Room persistence for completed trips (`CompletedTripEntity.kt`, `CompletedTripDao.kt`, update `AppDatabase.kt` and `TripRepository.kt`).
- [x] Task 3: Hook `ScreenOcrService.kt` to persist completed trips locally upon completion before syncing to Supabase.
- [x] Task 4: Design and implement the "Turno de Hoy" (Daily Shift & Trips History) card in `activity_main.xml` and wire data binding in `MainActivity.kt`.
- [x] Task 5: Run unit tests `./gradlew testDebugUnitTest`, verify no regressions, and record evidence.

## Evidence & Verification
- Commit: `1292b9c` on branch `fix/duplicate-completed-trips`
- Unit Tests: 223/223 passed in `:app:testDebugUnitTest`.
  - Added `shouldRelaxIdleCadenceWhenAccessibilityIsActiveToPreserveBatteryAndPreventOverheating` in `OcrThrottlePolicyTest.kt`.
- APK Build: Successfully assembled `v1.0.130 (Build 131)` in `dist/danub.apk`.
