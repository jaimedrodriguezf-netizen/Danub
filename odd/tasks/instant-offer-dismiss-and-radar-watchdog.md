# Feature: Instant Offer Dismissal & DrvBot-Style Radar Watchdog

## Specs
- **S1 (Instant Dismiss on Manual Close)**: When driver clicks the 'X' button or rejects, or when Uber screen returns to searching / online ("Estás conectado", "Radar de solicitud de viaje 0") without an offer card, immediately clear `OverlayManager.clearOfferEvaluation()` and `ScreenOcrService.clearActiveCardBounds()` in 0ms.
- **S2 (Continuous Watchdog for 5s Radar / Expired Offers)**: Mirror DrvBot's 400ms `vigilante` loop: while an offer is active, monitor the presence of `primary_touch_area` / offer card. If absent for 2 cycles (~700ms), automatically dismiss the offer and hide `CardBorderOverlay`.
- **S3 (OverlayManager Safety Auto-Dismiss)**: Ensure `OverlayManager.showOfferEvaluation` has an active auto-dismiss timer (defaulting to 12s if null) so overlays never freeze indefinitely on static map screens.
- **S4 (Verification & Build)**: Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Implement instant dismissal on 'isOnline' / click in `UberAccessibilityService.kt` and unlock `OverlayManager.updateStatus` (S1).
- [x] Task 2: Implement continuous 400ms offer card watchdog in `UberAccessibilityService.kt` and safety timeout in `OverlayManager.kt` (S2, S3).
- [x] Task 3: Run unit tests `./gradlew testDebugUnitTest`, verify 0 regressions, and assemble `dist/danub.apk` (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.171 (Build 172)` in `dist/danub.apk`.
- Dismissal Latency: 0ms on explicit user click / online transition; 800ms max via the 400ms background watchdog when Trip Radar offers expire; 12s safety timeout in `OverlayManager`.

## Log
- L1: User reported: "esta excelwnte, pwro ahora vamos a ver como se comporta drvbot cuando se cieera la tarjeta actualmw te yo cierro la tarjeta y se qu3da como la captura /tmp/7c1d8726-d4fe-4d97-ad52-4a11c9810450.jpg y de igualmten cuando sw sierra automaticamwnte revisa como esta impowlwntado" and "me parece que dira 5 segubdos puedes in etigar ?"
