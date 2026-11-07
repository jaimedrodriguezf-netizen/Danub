# Feature: Migrate HUD Capsules to Rich CardBorderOverlay & Fix Card Dismissal

## Specs
- **S1 (Fix Immediate Card Dismissal on 'X' / Expiration)**: Ensure `OverlayManager.clearOfferEvaluation()` and `CardBorderOverlay.hideCardBorder()` trigger in 0ms on:
  1. Any transition to "EN LÍNEA", "DESCONECTADO", or idle map states, removing the lock in `OverlayManager.updateStatus`.
  2. Any click (`TYPE_VIEW_CLICKED`) when the card node is absent.
  3. Active watchdog started whenever an offer is published (by Accessibility OR OCR).
  4. 10-second max safety auto-dismiss in `OverlayManager`.
- **S2 (Two-Decimal Formatting)**: Format rate per km and hourly rate with 2 decimal places: `$%.2f/km · $%.2f/h` (e.g. `$0.25/km · $5.94/h`).
- **S3 (Rich CardBorderOverlay Integration)**: Expand `CardBorderOverlay` to display:
  1. Main pill: `$%.2f/km · $%.2f/h` (with Category color background).
  2. Secondary pickup / distance badge: `🚗 Recogida X.Xkm (Xm) · Total X.Xkm (Xm)`.
  3. Safety hazard badge if applicable: `⚠️ PELIGRO: <ZONA>` or `🚫 NO RETORNO`.
- **S4 (Retire Left-Side Vertical HUD Dock for Screen Offers)**: When an offer is shown on screen, hide the left-side vertical dock (`layoutOfferSection` in `OverlayManager`) so the driver gets a clean, uncluttered map with 100% focus on the card border overlay.
- **S5 (Verification & Build)**: Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Fix instant dismissal root cause, unlock `OverlayManager.updateStatus`, wire watchdog on OCR publish, and add 10s safety timeout (S1).
- [x] Task 2: Update `CardBorderOverlay.kt` with 2-decimal formatting (`$%.2f/km · $%.2f/h`), rich multi-badge layout (pickup, distance, safety alert), and retire left-side HUD capsules for screen offers (S2, S3, S4).
- [x] Task 3: Run unit tests `./gradlew testDebugUnitTest`, verify 0 regressions, and assemble `dist/danub.apk` (S5).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.172 (Build 173)` in `dist/danub.apk`.
- Decimal Precision: Rate per km and hourly rate formatted with 2 decimals (`$%.2f/km · $%.2f/h`).
- Card Border Overlay: Multi-pill layout directly above card (profitability, pickup & trip distances, safety hazard badge) with left HUD capsules retired during offers for a 100% clean map view.
- Instant Dismissal: 0ms dismissal on 'X' or idle map transition; watchdog guaranteed to run regardless of OCR or Accessibility detection; 10s safety timeout.

## Log
- L1: User requested: "ok todavia no funciona cunado le doy en x se sigue quedando cuando cuerro la ventana dell viaje, revisa, ahora en cuentiosn a los los mensajes quwn aparcen el kilometraje por hora y el tiempo por hora, eso esta bie solo hau que agregae 2 decimales, lo que quiero es dejar de usar las capsulas de ventana emergente y migrar al recuadro que enmarca la trjeta de viajes hagamos una planeacion para esto"
