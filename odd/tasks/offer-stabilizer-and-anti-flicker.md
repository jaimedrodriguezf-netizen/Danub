# Feature: Offer Stabilizer, Temporal Consensus & Anti-Flicker

## Context
When an Uber trip offer pops up, frames captured during the entry slide-in animation or with background map noise can cause successive OCR reads to vary slightly (e.g. partial fare or missing leg). In the current implementation, every frame immediately redraws the floating HUD, causing noticeable flickering and risking displaying an incomplete intermediate reading.
The user requested an intelligent temporal consensus and stabilization system that compares readings across frames, locks the most complete and accurate reading, prevents HUD jitter/flicker, and flags discrepancies.

## Tasks
- [x] Task 1: Create pure domain `OfferStabilizer.kt` with consensus logic, completeness scoring, and anti-flicker locks.
- [x] Task 2: Write comprehensive TDD unit tests in `OfferStabilizerTest.kt` verifying consensus, jitter rejection, and offer transitions.
- [x] Task 3: Integrate `OfferStabilizer` into `ScreenOcrService.kt` to stabilize incoming evaluations before displaying them on `OverlayManager`.
- [x] Task 4: Run `./gradlew testDebugUnitTest`, assemble APK `v1.0.123 (Build 124)`, and publish to GitHub Releases via `github-apk-release` skill.

## Evidence & Verification
- Unit Tests: 61/61 tests passed in `:app:testDebugUnitTest`.
- Stabilizer Tests: 7/7 tests in `OfferStabilizerTest` covering initial publish, jitter retention, data upgrade, discrepancy flagging, and offer transitions.
- GitHub Release: Published `v1.0.123 (Build 124)` at https://github.com/jaimedrodriguezf-netizen/Danub/releases/tag/v1.0.123
- Distribution Artifacts: `dist/danub.apk` attached and distributed.
