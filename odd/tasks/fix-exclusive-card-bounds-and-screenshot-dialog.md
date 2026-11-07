# Feature: Fix Exclusive Offer Card Bounds, Clean Report Button, and Auto-Dismiss Screenshot Warning

## Specs
- **S1 (Accurate Exclusive Card Bounds in OCR & Accessibility)**:
  1. In `ScreenOcrService.kt`: Anchor `cardTop` strictly to the FIRST card header line (containing vehicle category: `UberX`, `Comfort`, `Flash`, `Moto`, `Black`, `Exclusivo`, `Priority` or fare `$X.XX`). Discard all map text above it (like "Hospital Gineco...", "Google") so the card border begins exactly on the card boundary.
  2. In `UberAccessibilityService.kt`: Inspect `windows` when `rootInActiveWindow` does not contain the card, matching DrvBot's multi-window inspection pattern.
- **S2 (Fix Report Button Clipping)**:
  In `OverlayManager.kt` and `overlay_unified_hud.xml`:
  Keep `btnVoteNegative` text strictly as `"👎"` (eliminate `"👎 Reportar error de lectura"` clipping). Style as a sleek 36x36dp semi-transparent floating round icon beside the card.
- **S3 (Auto-Dismiss Uber Screenshot Warning)**:
  In `UberAccessibilityService.kt`: Detect Uber's screenshot policy dialog ("Tomar capturas de pantalla o compartir direcciones fuera de la App infringe los términos...") and auto-click "Aceptar" to protect the driver.
- **S4 (Verification & Build)**:
  Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Fix exclusive card top anchor in `ScreenOcrService.kt` and multi-window lookup in `UberAccessibilityService.kt` (S1).
- [x] Task 2: Fix `btnVoteNegative` clipping in `OverlayManager.kt` and `overlay_unified_hud.xml` (S2).
- [x] Task 3: Auto-dismiss Uber screenshot policy warning dialog in `UberAccessibilityService.kt` (S3).
- [x] Task 4: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.177 (Build 178)` in `dist/danub.apk`.
- Exclusive Card Anchoring: `ScreenOcrService` filters out map POIs ("Hospital Gineco...") by anchoring `cardTop` strictly to the first vehicle/fare header line (`UberX`, `Comfort`, `$`), preventing empty gaps above the card.
- Report Button: Clean 38x32dp transparent button with emoji `"👎"` (text wrapping and clipping completely eliminated).
- Anti-Screenshot Warning: `UberAccessibilityService` automatically detects Uber's terms warning dialog ("Tomar capturas de pantalla o compartir direcciones...") and auto-clicks "Aceptar" instantly.

## Log
- L1: User reported: "ahora ha un bug revisa cuabdo salen tarjetas que son de interes me sale perfecto el recuadro a tiempo pero cuando es de tarjeta principal /tmp/9e795260-1cd0-4496-8b53-0abe9785db3d.jpg y ademas me salio este m3nssje de uber /tmp/6610bfaa-de79-469c-9789-e0295062c065.jpg revisa"
