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
- [x] T3a [S4] Port pure detection policies/stabilizer/analytics parsers with v1 tests. Route: inline. Evidence: OfferStabilizer, OfferExtrasParser, OfferAddressParser, QuitoZoneCatalog, UberAppStateEvaluator, UberOfferPresencePolicy, OcrThrottlePolicy, OcrCardBoundsPolicy, OfferCardLinePolicy, ScreenRoiCalculator, OcrOverlayExclusionFilter, ScreenCaptureTokenValidator, RectBounds; 302/302 `:danub2:testDebugUnitTest` green.
- [ ] T4 [S4] Trip lifecycle state machine + diagnostics. Route: inline (re-evaluate).
- [ ] T5 [S3,S4] Data layer: Supabase auth, private owner-scoped history/shifts, local offline sync. Route: inline (re-evaluate).
- [ ] T6 [S4] History/analytics UI, feedback and rating flows. Route: inline (re-evaluate).
- [x] T6a [S4] Manual offer evaluator screen: paste offer text, evaluate via ported parser/metrics/categorizer/safety, show category, profit, per-km/hour rates and warnings. Route: inline. Evidence: verified on `danub_test` emulator with `$15.00 - 20 min (10.0 km)` -> Excelente, neto $13.81, $1.38/km, $41.42/h.
- [x] T6b [S4] In-app updater for Danub 2: check (auto + manual), download with SHA-256/version/signer verification, unknown-sources permission flow, explicit system installer handoff. Route: inline. Evidence: 226/226 `:danub2:testDebugUnitTest` green, `:danub2:assembleDebug` OK, `docs/danub2-updates.md`; channel not published yet.
- [x] T7 [S4] Publish Danub 2 update channel (`danub2-update-latest`) and first release (requires explicit user go-ahead). Route: inline (re-evaluate). Evidence: release `danub2-v2.0.1` (prerelease, Build 2) with `danub2-v2.0.1.apk` (sha256 b7bd327f...); `danub2-update-latest` has `update.json`; live metadata and APK URLs return 200.

## Log

- L1 (2026-12-17, user): "Vamos con dannun 2" — start Danub 2 now that the v1 database hardening is applied and verified.
- L2 (2026-12-17, proposal): Orchestrator proposed a new Kotlin + Jetpack Compose modular app reusing the hardened Supabase backend and proven v1 detection/domain logic, with staged delivery. User replied "Cómo una app" — confirmed a new independent app (module `:danub2` inside this repo, parallel install).
- L3 (2026-12-17, design): T1 scope decided: module `:danub2`, applicationId `com.danub.v2`, Compose BOM 2024.02.02, compose compiler 1.5.10, Kotlin 1.9.22 (same root plugin as v1). Guard v1 auto-versioning so `:danub2` tasks never bump v1 `version.properties`.
- L4 (2026-12-17, T1 done): `:danub2` module builds (debug APK ~8.6 MB), Compose dark/light theme + home roadmap screen, AppIdentityTest pins parallel applicationId, v1 build script auto-version guard verified (`version.properties` unchanged after `:danub2:assembleDebug`), v1 unit suite green.
- L5 (2026-12-17, T2 done): ported pure offer domain/pricing to `com.danub.v2.domain` (OfferData, CalculationMetrics, TripEvaluation, Category, OperationMode, CostConfiguration, MetricsEngine, ProfitabilityCategorizer, SafetyEvaluation model) with 39 ported tests; `:danub2:testDebugUnitTest` 40/40 green. Parser + SafetySecurityGuard + TripProfitabilityCalculator deferred to T3.
- L6 (2026-12-17, T2b done): ported full text parsing/safety chain (OfferTextParser, OfferCardAnchorValidator, SafetySecurityGuard, QuitoCiclopaseoGuard, TripProfitabilityCalculator) and their v1 tests; `:danub2:testDebugUnitTest` 199/199 green. Next: T3 runtime detection (accessibility/OCR/overlays).
- L7 (2026-12-17, user): "Sería bueno implementar la instalación desde la app para actualizar más rápido" — in-app update download + installer flow requested for Danub 2 before continuing T3.
- L8 (2026-12-17, T6b done): ported v1 `update` package to `com.danub.v2.update`, new metadata channel tag `danub2-update-latest`, own `danub2/version.properties` (2.0.1 code 2), FileProvider + REQUEST_INSTALL_PACKAGES, Compose update dialogs (UpdateViewModel/UpdateDialogHost), home "Buscar actualizaciones" button + silent resume check, docs/danub2-updates.md. Tests 226/226 green. Live installer/permission handoff still needs device verification; channel publication pending user authorization.
- L9 (2026-12-18, T7 done): user said "Ok" to publish channel + first APK. Pushed branch `feat/danub2-foundation` and tag `danub2-v2.0.1`; published prerelease `danub2-v2.0.1` (Build 2) with `danub2-v2.0.1.apk` (sha256 `b7bd327f185ba3fe522d3bc993200add069e2511bd3330ffcfaf05e4c4d10357`), created `danub2-update-latest` prerelease with `update.json`. Verified live metadata and APK HTTP 200. Docs updated (metadata file must be named `update.json`). Remaining: device/emulator verification of live installer + permission handoff; T3 detection runtime next.
- L10 (2026-12-18, user): "Ya la instale me sale elenu principal pero no funciona nada ningún boto solo el de actulizacions" — expected: published build only has foundation + updater; roadmap cards are informational. Clarified in HomeScreen copy and continued T3: ported pure detection policies/stabilizer/parsers (T3a, 302 tests green). Runtime services/overlays (HUD) still pending for T3.
- L11 (2026-12-18, user): "Yo pensé que instalaste un emulador y lo hiciste funcionar aunque sea lo básico" — started `danub_test` emulator and verified Danub 2 on it. Implemented T6a manual offer evaluator (Compose) + home button; emulator verification: home renders, Evaluar oferta manual accepts text, result Excelente ($13.81 neto, $1.38/km, $41.42/h), and "Buscar actualizaciones" hit live channel showing "Estás al día (código 3, remota 2)". Local test build was v2.0.2 (code 3); `danub2/version.properties` reverted to published 2.0.1 (code 2) until next release is authorized. T3 runtime detection/HUD still next.
