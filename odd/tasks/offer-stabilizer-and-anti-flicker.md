# Feature: Offer Stabilizer, Temporal Consensus & Anti-Flicker

## Context
When an Uber trip offer pops up, frames captured during the entry slide-in animation or with background map noise can cause successive OCR reads to vary slightly (e.g. partial fare or missing leg). In the current implementation, every frame immediately redraws the floating HUD, causing noticeable flickering and risking displaying an incomplete intermediate reading.
The user requested an intelligent temporal consensus and stabilization system that compares readings across frames, locks the most complete and accurate reading, prevents HUD jitter/flicker, and flags discrepancies.

## Tasks
- [ ] Task 1: Create pure domain `OfferStabilizer.kt` with consensus logic, completeness scoring, and anti-flicker locks.
- [ ] Task 2: Write comprehensive TDD unit tests in `OfferStabilizerTest.kt` verifying consensus, jitter rejection, and offer transitions.
- [ ] Task 3: Integrate `OfferStabilizer` into `ScreenOcrService.kt` to stabilize incoming evaluations before displaying them on `OverlayManager`.
- [ ] Task 4: Run `./gradlew testDebugUnitTest`, assemble APK `v1.0.123 (Build 124)`, and publish to GitHub Releases via `github-apk-release` skill.
