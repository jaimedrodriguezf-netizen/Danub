# Feature: Purge Dead Code, Precompile Heavy Regexes & Clean Compiler Warnings

## Specs
- **S1 (Precompile Regexes in OfferTextParser)**: Move all 17 instance-level regular expressions into `companion object` so they are compiled once at class load time, eliminating CPU allocation and regex compilation overhead on every parser invocation.
- **S2 (Purge Unused Fields & Constants)**:
  1. In `ScreenOcrService.kt`: Remove unused constants `EXTRA_RESULT_CODE`, `EXTRA_RESULT_DATA`, `DEDUPLICATION_WINDOW_MS`, and unused getter `isImmediateScanRequested`.
  2. In `UberAccessibilityService.kt`: Remove unused constant `DEDUPLICATION_WINDOW_MS` and clean unused `reason` parameter.
  3. In `OverlayManager.kt`: Clean unused `source` parameter warning.
  4. In `MainActivity.kt`: Update legacy `"UberDanCrashPrefs"` key to `"DanubCrashPrefs"`.
- **S3 (Verification & Build)**:
  Run unit test suite `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Precompile all OfferTextParser regexes in `companion object` (S1).
- [x] Task 2: Purge unused constants and resolve compiler warnings across `ScreenOcrService.kt`, `UberAccessibilityService.kt`, and `OverlayManager.kt` (S2).
- [x] Task 3: Run unit tests `./gradlew testDebugUnitTest`, verify 0 regressions, and assemble `dist/danub.apk` (S3).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.185 (Build 186)` in `dist/danub.apk`.
- Zero Compiler Warnings: All unused parameter warnings in `OverlayManager`, `UberAccessibilityService`, and `CardBorderOverlay` resolved.
- Regex Precompilation: All 17 regular expressions in `OfferTextParser` precompiled in `companion object`, cutting parser instantiation time and avoiding memory reallocations.
- Dead Constants Cleaned: Unused keys (`DEDUPLICATION_WINDOW_MS`, `EXTRA_RESULT_CODE`, `EXTRA_RESULT_DATA`, `isImmediateScanRequested`) removed across service layers; crash preference updated to `DanubCrashPrefs`.

## Log
- L1: User requested comprehensive stabilization, performance, scalability, and dead/redundant/hardcoded code purge: "ok ahora si con todo 3wte contexto vamos a 3stabilizar la app vamos a buscar vulnerabilidsdes, rendimiento, escalabilidad y codigo mierto hardcoreado redundsnte"
