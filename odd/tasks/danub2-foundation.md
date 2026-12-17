# Feature: Danub 2 foundation

- Objective: Start Danub 2 as a new, modular Android app (Kotlin + Jetpack Compose) inside this repo, reusing the hardened Supabase backend and porting proven v1 logic incrementally without touching the v1 app.
- Branch: `feat/danub2-foundation`
- Test runner: `./gradlew :danub2:testDebugUnitTest` and `./gradlew :danub2:assembleDebug`

## Specs

- S1: Danub 2 is a new independent Android application module `:danub2` in this repo, with its own `applicationId` (`com.danub.v2`), installable in parallel with Danub v1. Building or testing `:danub2` must not modify v1 versioning, assets or behavior.
- S2: Stack is Kotlin 17 + Jetpack Compose Material3 (minSdk 26, compile/target 34), single-activity, layered packages (`core`, `domain`, `data`, `detection`, `overlay`, `service`, `ui`), with manual dependency composition and unit tests for pure logic.
- S3: Reuse the hardened owner-scoped Supabase schema and port proven v1 logic (offer parser/extras, trip state machine, analytics) incrementally with tests instead of copying monolith files.
- S4: Delivery order: foundation scaffold -> core offer domain -> offer detection/HUD -> trip lifecycle -> data/sync/history UI -> feedback/rating -> in-app updates/release pipeline.

## Tasks

- [x] T1 [S1,S2] Compose app module scaffold: Gradle config, manifest, theme, Compose home screen, unit test, v1 version guard. Route: inline. Evidence: `:danub2:testDebugUnitTest` 1/1 OK, `:danub2:assembleDebug` OK, v1 version.properties unchanged; `:app:testDebugUnitTest` OK.
- [x] T2 [S3] Port core offer domain + profit/analytics logic from v1 with tests. Route: inline. Evidence: OfferData, CalculationMetrics, TripEvaluation, Category, OperationMode, CostConfiguration, MetricsEngine, ProfitabilityCategorizer, SafetyEvaluation model + 39 ported tests green. Parser, SafetySecurityGuard and TripProfitabilityCalculator end-to-end deferred to T3.
- [x] T2b [S3] Port OfferTextParser, OfferCardAnchorValidator, SafetySecurityGuard, QuitoCiclopaseoGuard and TripProfitabilityCalculator with v1 tests. Route: inline. Evidence: `:danub2:testDebugUnitTest` 199/199 green.
- [ ] T3 [S4] Offer detection runtime stack: accessibility service, OCR pipeline, capture/ROI policies and overlays/HUD. Route: inline (re-evaluate).
- [ ] T4 [S4] Trip lifecycle state machine + diagnostics. Route: inline (re-evaluate).
- [ ] T5 [S3,S4] Data layer: Supabase auth, private owner-scoped history/shifts, local offline sync. Route: inline (re-evaluate).
- [ ] T6 [S4] History/analytics UI, feedback and rating flows. Route: inline (re-evaluate).
- [ ] T7 [S4] In-app update channel and release pipeline for Danub 2. Route: inline (re-evaluate).

## Log

- L1 (2026-12-17, user): "Vamos con dannun 2" — start Danub 2 now that the v1 database hardening is applied and verified.
- L2 (2026-12-17, proposal): Orchestrator proposed a new Kotlin + Jetpack Compose modular app reusing the hardened Supabase backend and proven v1 detection/domain logic, with staged delivery. User replied "Cómo una app" — confirmed a new independent app (module `:danub2` inside this repo, parallel install).
- L3 (2026-12-17, design): T1 scope decided: module `:danub2`, applicationId `com.danub.v2`, Compose BOM 2024.02.02, compose compiler 1.5.10, Kotlin 1.9.22 (same root plugin as v1). Guard v1 auto-versioning so `:danub2` tasks never bump v1 `version.properties`.
- L4 (2026-12-17, T1 done): `:danub2` module builds (debug APK ~8.6 MB), Compose dark/light theme + home roadmap screen, AppIdentityTest pins parallel applicationId, v1 build script auto-version guard verified (`version.properties` unchanged after `:danub2:assembleDebug`), v1 unit suite green.
- L5 (2026-12-17, T2 done): ported pure offer domain/pricing to `com.danub.v2.domain` (OfferData, CalculationMetrics, TripEvaluation, Category, OperationMode, CostConfiguration, MetricsEngine, ProfitabilityCategorizer, SafetyEvaluation model) with 39 ported tests; `:danub2:testDebugUnitTest` 40/40 green. Parser + SafetySecurityGuard + TripProfitabilityCalculator deferred to T3.
- L6 (2026-12-17, T2b done): ported full text parsing/safety chain (OfferTextParser, OfferCardAnchorValidator, SafetySecurityGuard, QuitoCiclopaseoGuard, TripProfitabilityCalculator) and their v1 tests; `:danub2:testDebugUnitTest` 199/199 green. Next: T3 runtime detection (accessibility/OCR/overlays).
