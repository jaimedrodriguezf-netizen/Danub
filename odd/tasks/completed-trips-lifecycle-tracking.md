# Feature: Reliable Completed Trips Lifecycle Tracking

## Context
Production audit revealed that while incoming offers are successfully recorded in `public.trips` (55+ offers), completed trips in the afternoon (e.g. trips for passengers Luis and Yesenia) were never recorded in `public.completed_trips`.
Root Cause: `ScreenOcrService.kt` guarded `stateMachine.onInTripDetected()` behind `if (!UberAccessibilityService.isAccessibilityRunning)`. When the driver enabled the Danub accessibility service, this condition evaluated to `false`, preventing the state machine from ever entering `IN_TRIP`. Consequently, when trips finished, `onTripCompletedDetected()` was never fired.

## Tasks
- [x] Task 1: Decouple trip state machine in `ScreenOcrService.kt` from accessibility running flag so `onInTripDetected()`, `onSearchingDetected()`, and `onTripCompletedDetected()` run unconditionally.
- [x] Task 2: Expand active trip & completion detection patterns in `ScreenOcrService.kt` and `UberAccessibilityService.kt` to cover PIN entry, navigating, reaching dropoff, and completing rides.
- [x] Task 3: Add and run unit tests in `UberTripStateMachineTest.kt` verifying state machine transitions from offer to in-trip to completed trip record.
- [x] Task 4: Run full test suite `./gradlew testDebugUnitTest`, assemble debug APK, and publish `v1.0.121` via GitHub Releases skill.

## Evidence & Verification
- Unit Tests: 54/54 tests passed in `:app:testDebugUnitTest`.
- GitHub Release: Published `v1.0.121 (Build 122)` at https://github.com/jaimedrodriguezf-netizen/Danub/releases/tag/v1.0.121
- Artifacts: `danub.apk` attached and distributed.
