# Feature: Deep Stabilization - Vulnerabilities, Performance & Scalability

## Specs
- **S1 (Lifecycle Cleanup on Service Stop)**: In `ScreenOcrService.onDestroy()` and `UberAccessibilityService.onDestroy()`, guarantee immediate cleanup of all active card bounds, border overlays, and HUD states so stopping the service leaves zero orphan overlays on screen.
- **S2 (Memory & GC Optimization in CardBorderOverlay)**: In `BorderCanvasView.onDraw`, eliminate per-frame allocations by reusing dedicated `RectF` instances and defensive list copying to prevent `ConcurrentModificationException`.
- **S3 (Lifecycle-Safe Coroutine Scope in OverlayManager)**: In `OverlayManager.kt`, replace unconfined `CoroutineScope(Dispatchers.IO).launch` with a supervised `overlayScope` (`Dispatchers.IO + SupervisorJob()`) with safe cancellation.
- **S4 (Resilient Offline Completed Trips Queue)**: In `ScreenOcrService.kt`, if `recordCompletedTrip` fails due to network outage (e.g. driving in a tunnel or basement), enqueue the payload locally in `SharedPreferences` and retry syncing automatically on reconnect or `onResume`.
- **S5 (Verification & Build)**: Run unit tests `./gradlew testDebugUnitTest` and assemble APK.

## Tasks
- [x] Task 1: Clean overlays and active bounds in `ScreenOcrService.onDestroy()` and `UberAccessibilityService.onDestroy()` (S1).
- [x] Task 2: Eliminate GC churn in `CardBorderOverlay.kt` with reusable `RectF` instances and defensive copy (S2).
- [x] Task 3: Supervised `overlayScope` in `OverlayManager.kt` replacing unconfined coroutine scope (S3).
- [x] Task 4: Offline completed trip queue and auto-retry sync in `ScreenOcrService.kt` and `MainActivity.kt` (S4).
- [x] Task 5: Run unit tests `./gradlew testDebugUnitTest` and assemble APK (S5).

## Evidence & Verification
- Unit Tests: 241/241 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.183 (Build 184)` in `dist/danub.apk`.
- Lifecycle Cleanup: Zero orphan overlays when stopping OCR or Accessibility services.
- Zero GC Churn: `CardBorderOverlay` reuses static `RectF` instances for card and chips drawing; thread-safe defensive copying.
- Supervised Coroutines: All async tasks in `OverlayManager` run inside a lifecycle-safe `SupervisorJob()` scope.
- Offline Completed Trips Queue: If network drops while completing a ride, the trip payload is queued locally and automatically retried upon reconnection or `onResume`.

## Log
- L1: User requested deep stabilization on vulnerabilities, performance, and scalability: "ok ahora si con todo 3wte contexto vamos a 3stabilizar la app vamos a buscar vulnerabilidsdes, rendimiento, escalabilidad"
