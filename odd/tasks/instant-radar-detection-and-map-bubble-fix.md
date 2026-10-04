# Feature: Instant Radar Detection (4s Offers) and Map Bubble Purge

## Context
Analysis of real production feedback reports sent at 18:23-18:28 Ecuador time revealed two critical patterns:
1. Fast Radar Offers (4s duration) were missed or delayed:
   - Root Cause: `hasOfferKeyword` in `UberAccessibilityService` lacked keywords like `radar`, `solicitud`, `oferta`, `nuevo viaje`. Without these, in-app radar popups did not trigger burst mode and fell back to the 3.5s idle OCR scan interval, causing 4-second offers to disappear before being scanned.
2. Trip Duration Inflation from Map Traffic Bubbles:
   - Root Cause: In report `425b6888`, background map surge/traffic bubbles like `1-18 min`, `1-6 min`, `1-10 min` were parsed as trip stops, inflating a 27-minute trip to 60 minutes.

## Tasks
- [x] Task 1: Strip map traffic range bubbles (`\b[0-9]+-[0-9]+\s*min\b`) in `OfferTextParser.kt` and add unit test verifying report `425b6888` parses in 27 min instead of 60 min.
- [x] Task 2: Expand `hasOfferKeyword` in `UberAccessibilityService.kt` to instantly trigger burst mode on radar and incoming request events (`radar`, `solicitud`, `oferta`, `nuevo viaje`).
- [x] Task 3: Reduce idle foreground scan interval from 3500ms to 1800ms in `OcrThrottlePolicy.kt` and `ScreenOcrService.kt`.
- [x] Task 4: Run full `./gradlew testDebugUnitTest`, compile debug APK `v1.0.124 (Build 125)`, and publish to GitHub Releases via `github-apk-release` skill.

## Evidence & Verification
- Unit Tests: 62/62 tests passed in `:app:testDebugUnitTest`.
- Verified Report #70 Test: Passes with exact 27 min duration and 10.1 km distance.
- GitHub Release: Published `v1.0.124 (Build 125)` at https://github.com/jaimedrodriguezf-netizen/Danub/releases/tag/v1.0.124
- Distribution: `danub.apk` attached and distributed.
