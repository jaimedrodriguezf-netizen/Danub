# Feature: Fix Duplicate Completed Trips and State Machine Re-triggering

## Context
Analysis of real-world driver shifts on 2026-10-05 revealed that completed trips were being duplicated in `public.completed_trips` in rapid succession (e.g. 5 duplicate records for a single $2.40 ride, and 4 consecutive records of 46-56s for a $1.22 ride).
Root Causes:
1. `UberTripStateMachine.onTripCompletedDetected()` transitioned to `TRIP_COMPLETED` without clearing `currentAcceptedOffer` or resetting `tripStartTimestamp`.
2. When transitioning from `TRIP_COMPLETED` back to `IN_TRIP` (triggered by residual screen text or accessibility events), the old offer remained active, causing subsequent `onSearchingDetected()` calls (after 45s) to record another trip with the exact same offer.
3. In `UberAccessibilityService.kt`, `isCompletedTrip` detection did not return or prevent fall-through to `isActiveTrip`, calling `notifyInTripDetected()` in the very same event cycle as `notifyTripCompletedDetected()`.
4. In `UberTripStateMachine`, direct transition from `TRIP_COMPLETED` to `IN_TRIP` was allowed, causing residual screen text bounce.

## Tasks
- [x] Task 1: Fix `UberTripStateMachine.kt` lifecycle - clear `currentAcceptedOffer` and `tripStartTimestamp` upon trip completion, pass explicit `now` timestamp, and disallow immediate re-entry from `TRIP_COMPLETED` to `IN_TRIP`.
- [x] Task 2: Fix `UberAccessibilityService.kt` - prevent fall-through from `isCompletedTrip` to `isActiveTrip` and set "🏁 VIAJE COMPLETADO" status on completion.
- [x] Task 3: Write comprehensive unit tests in `UberTripStateMachineTest.kt` verifying no duplicate completed trip records on repeated search/completion cycles, offer consumption, and false positive rejection.
- [x] Task 4: Run `./gradlew testDebugUnitTest`, verify all unit tests pass, and record evidence.

## Evidence & Verification
- Commit: `86e1c4b` on branch `fix/duplicate-completed-trips`
- Unit Tests: 222/222 tests passed in `:app:testDebugUnitTest`.
  - Added `testOfferIsClearedUponTripCompletion`
  - Added `testCannotDirectlyTransitionFromTripCompletedToInTrip`
  - Added `testRepeatedSearchingCallsDoNotDuplicateCompletionRecord`
  - Added `testShortInTripWithoutOfferReturnsToSearchingWithoutEmittingGhostRecord`
  - Added `testLongInTripWithoutOfferCompletesNormallyOnSearching`
