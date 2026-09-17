# Feature: Persistent HUD and Service Lifecycle

## Context
Drivers need the overlay HUD and background service to stay permanently visible and running across all apps (home screen, Google Maps, Waze, etc.), so incoming Uber notifications and offers are never missed and the app is never perceived as closed.

## Tasks
- [x] Task 1: Update OverlayManager to keep HUD permanently visible even when Uber is in background.
- [x] Task 2: Update UberAccessibilityService to maintain HUD active and responsive across background transitions.
- [x] Task 3: Update ScreenOcrService to use START_STICKY for service persistence.
- [x] Task 4: Run unit tests to verify zero regressions.
