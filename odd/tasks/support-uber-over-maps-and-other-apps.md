# Feature: Support Uber Offers Over Google Maps and Other Apps (DrvBot Pattern)

## Specs
- **S1 (Global Accessibility Scope)**: Remove package restrictions from `app/src/main/res/xml/accessibility_service_config.xml` (mirroring DrvBot's `optimizador_config.xml`) so Android delivers window and overlay events while running Google Maps (`com.google.android.apps.maps`), Waze (`com.waze`), or any foreground application.
- **S2 (Multi-Window Overlay Detection)**: In `UberAccessibilityService.kt`:
  When events occur from any package (Maps, Waze, SystemUI), inspect `windows` to identify floating Uber windows or dialogs (`com.ubercab.driver`). If an offer card (`primary_touch_area`) is detected over another app:
  1. Trigger immediate OCR burst.
  2. Anchor CardBorderOverlay and process the floating offer in real time.
- **S3 (Context-Aware Dynamic OCR ROI)**: In `ScreenOcrService.kt`:
  - When driver is inside Uber (`isUberForeground == true`): Apply 42% top crop (`topCropRatio = 0.42f`) to ignore the map and keep 45ms inference speed.
  - When driver is in Google Maps / other apps (`isUberForeground == false`): Apply minimal top crop (`topCropRatio = 0.04f`) so Android Heads-Up Notifications (notificaciones flotantes superiores) and top banners are 100% visible to OCR.
- **S4 (Verification & Build)**:
  Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Remove package restriction in `accessibility_service_config.xml` (S1).
- [x] Task 2: Implement multi-window inspection over Google Maps/Waze in `UberAccessibilityService.kt` (S2).
- [x] Task 3: Context-aware dynamic OCR ROI for background/Maps notifications in `ScreenOcrService.kt` and `ScreenRoiCalculator.kt` (S3).
- [x] Task 4: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S4).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.181 (Build 182)` in `dist/danub.apk`.
- Global Accessibility Scope: `android:packageNames` removed from `accessibility_service_config.xml`, matching DrvBot's pattern so window events are delivered regardless of whether Google Maps, Waze, or the home launcher is active.
- Multi-Window Overlay Detection: `UberAccessibilityService` inspects `windows` for `com.ubercab.driver` floating overlays while Maps/Waze runs in foreground.
- Dynamic Context-Aware OCR ROI: 42% top-crop when inside Uber (preserving 45ms speed), 4% top-crop when navigating in Google Maps/Waze (capturing heads-up notification banners).

## Log
- L1: User requested: "ok ahora quiero que investigues con rea la app de dvrbot como fubciona sobre otras aplocaciones ya que actualmente solo esta sobre la app de iber y pot ejemplo si estoy en maps la app no lee dime si me entendisye" and "ok dale"
