# Danub 2 Offer Reading & HUD (MVP)

Danub 2 reads Uber Driver offer cards and shows a floating evaluation HUD. This is the minimum viable assistant; trip lifecycle, history and cloud sync come later.

## Pipeline

1. **Reading sources**
   - `DanubAccessibilityService` (`com.danub.v2.service`): reads text from Uber Driver (`com.ubercab.driver` / any `*ubercab*` package) accessibility windows.
   - `ScreenOcrService`: MediaProjection + on-device ML Kit text recognition (`play-services-mlkit-text-recognition`) for offer cards that are drawn without accessible text. Captures at 75% display scale every ~700 ms while active.
2. **Detection gate** — `OfferDetectionEngine`:
   - Requires `OfferCardAnchorValidator.isOfferCardPresent(text)` (real offer card markers, rejects idle/radar/chat screens).
   - Evaluates with the ported `TripProfitabilityCalculator` (parser + Ecuador cost model + profitability categorizer + safety guards).
   - Rejects incomplete metrics (pay/dist/duration must be positive).
3. **HUD** — `OfferOverlayController`: non-touchable `TYPE_APPLICATION_OVERLAY` pill (top-center) with verdict, pay, net profit, net $/h, net $/km and pickup warning. Auto-dismisses after 12 s and hides when OCR sees the offer card disappear for 2 frames.

## Permissions (Home screen "Asistente automático")

- **Ventana flotante** (`SYSTEM_ALERT_WINDOW`): required for the HUD overlay.
- **Accesibilidad** (`BIND_ACCESSIBILITY_SERVICE`): optional fast reading path; opened via Android Accessibility settings.
- **Lectura de pantalla** (MediaProjection consent): starts `ScreenOcrService` foreground service; notification shows a `Detener` action.
- `Probar lectura` opens a simulated offer card (Uber Priority `$1.56`, 0.7 km pickup, 2.3 km trip, 9 min) so the OCR + HUD path can be verified without Uber.

## Default calculation assumptions

Defaults come from `CostConfiguration` (ported from v1): fuel `$3.21/gal`, `7.0 L/100 km`, maintenance `$0.035/km`, depreciation `$0.025/km`, target `$8.00/h`, minimum acceptable `$0.35/km`, green `$0.60/km`, orange `$0.45/km`. Settings UI for these values is not yet ported.

## Verification boundary

- JVM tests cover `OfferDetectionEngine`, anchor validation, parser, metrics and categorizer (305 tests).
- `ScreenOcrService` uses MediaProjection; on Android 14 it requires `FOREGROUND_SERVICE_MEDIA_PROJECTION` and a `mediaProjection` foreground service.
- Real Uber Driver offer reading still requires device testing; the emulator has no Uber Driver app, so only the simulated card path is verified there.
