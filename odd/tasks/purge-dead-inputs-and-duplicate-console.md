# Feature: Purge Dead Compatibility Inputs & Duplicate Console in MainActivity

## Specs
- **S1 (Purge Dead 0x0dp EditTexts)**:
  1. In `activity_main.xml`: Remove dead 0x0dp compatibility fields `etMaxSpeedPickupMinutes`, `etMaxSpeedPickupDistanceKm`, and `etQuickMinRate`.
  2. In `MainActivity.kt`: Remove declarations, `findViewById` bindings, `setupQuickRateSync()`, and dummy preferences references for these three fields.
- **S2 (Consolidate Logs Console)**:
  1. In `activity_main.xml`: Purge redundant `cardLiveOcrConsole` from Tab 1 (Turno) so the main dashboard is completely clean and uncluttered.
  2. In `MainActivity.kt`: Remove duplicate log bindings (`tvMainLiveLogs`, `scrollMainLogs`, `btnClearMainLogs`, `btnCopyMainLogs`), keeping the official logs console in Tab 5 (Ajustes).
- **S3 (Verification & Build)**:
  Run unit test suite `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Purge dead 0x0dp inputs and redundant console card from `activity_main.xml` (S1, S2).
- [x] Task 2: Remove dead bindings, duplicate log flow collector, and `setupQuickRateSync` from `MainActivity.kt` (S1, S2).
- [x] Task 3: Run unit tests `./gradlew testDebugUnitTest`, verify 0 regressions, and assemble `dist/danub.apk` (S3).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.187 (Build 188)` in `dist/danub.apk`.
- Dead Code Purged:
  - 3 invisible 0x0dp compatibility fields (`etMaxSpeedPickupMinutes`, `etMaxSpeedPickupDistanceKm`, `etQuickMinRate`) completely purged from XML and Kotlin.
  - Redundant live OCR console (`cardLiveOcrConsole`) purged from Tab 1 (Turno), leaving the dashboard 100% focused on driving and the RangeSliders.
  - Duplicate StateFlow log collection in `MainActivity.kt` removed; official diagnostic logs cleanly consolidated into Tab 5 (Ajustes).

## Log
- L1: User authorized purging dead fields and duplicate console in MainActivity: "si dale"
