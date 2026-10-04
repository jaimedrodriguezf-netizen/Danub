# Feature: Direct Trip Persistence and Parser Fixes

## Context
Analysis of real production data in Supabase revealed:
1. `public.trips` table has 0 rows because `TripRepository` relied strictly on `WorkManager` with `ExistingWorkPolicy.KEEP` and a broken URL fallback in `SupabaseSyncWorker`. In MIUI / HyperOS background execution, WorkManager tasks are routinely suppressed or dropped.
2. Production feedback reports (`f8381f82` and `f902c6c2`) revealed severe OCR parser defects:
   - `Total: 24 min (4.3 km)` with `$1.94` fare parsed the `24` as `$24.0` fare because `contextualPayRegex` matched `Total: 24`, causing a catastrophic false positive calculation.
   - `Viaje:l h 19 min` failed to parse the 1 hour duration because OCR produced the letter `l` instead of digit `1`.

## Tasks
- [x] Task 1: Fix immediate cloud sync in `TripRepository` and fallback URL bug in `SupabaseSyncWorker`.
- [x] Task 2: Add TDD unit regression tests in `OfferTextParserTest.kt` for `Total: 24 min` false fare and `l h / I h` OCR hour misread.
- [x] Task 3: Refactor `OfferTextParser` to make tests pass GREEN, ensuring duration after "total" is excluded from pay and OCR letters `l`/`I` before `h` are recognized.
- [x] Task 4: Run full `./gradlew testDebugUnitTest` and assemble updated APK into `dist/`.

## Evidence & Verification
- Unit Tests: 53/53 tests passed in `:app:testDebugUnitTest`.
- RED -> GREEN: `testParseReportF8381f82_totalDurationNotParsedAsPay` and `testParseReportF902c6c2_ocrLetterBeforeHoursRecognized` observed failing, then passing.
- APK Artifact: `dist/uber-profit-analyzer.apk` updated to v1.0.119 (Build 120).
- Web Download: `dist/index.html` updated with v1.0.119 (Build 120).
