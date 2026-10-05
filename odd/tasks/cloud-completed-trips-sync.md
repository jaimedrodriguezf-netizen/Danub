# Feature: Cloud Completed Trips Sync & Bootstrap

## Context
When the driver installed v1.0.132, the local Room database had just introduced `completed_trips` in v2. Since earlier trips today were recorded on v1.0.129 (which only pushed to Supabase without storing in local Room), the driver's local phone database starts with 0 trips.
Solution: Implement cloud pull synchronization in `TripRepository` and `SupabaseClient` so that when `MainActivity` starts, it pulls today's completed trips from Supabase and hydrates Room local database.

## Tasks
- [x] Task 1: Add `fetchTodayCompletedTrips` to `SupabaseClient.kt` to query `/rest/v1/completed_trips?created_at=gte.<sinceIso>`.
- [x] Task 2: Implement `syncCompletedTripsFromCloud` in `TripRepository.kt` to pull and insert missing trips into Room `completed_trips` without duplicates.
- [x] Task 3: Call `syncCompletedTripsFromCloud` on `MainActivity.kt` startup and on pull/resume.
- [x] Task 4: Run unit tests, verify build, and publish v1.0.133.

## Evidence & Verification
- Commit: `ef29f95` on branch `feat/cloud-completed-trips-sync`
- Unit Tests: 226/226 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.133 (Build 134)` in `dist/danub.apk`.
