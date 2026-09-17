# Design Document: UberDan OCR & Overlay Pipeline

## Architecture Overview
The system follows Clean Architecture principles with clear separation between OS sensors, domain calculators, storage repositories, and overlay presentation:

```
+--------------------------------------------------------------------+
|                         Android OS Layer                           |
|  [MediaProjection]       [AccessibilityService]     [WindowManager]|
+---------+--------------------------+-----------------------+-------+
          | (Raw Image Frames)       | (Window State Events) | (Overlay View)
          v                          v                       ^
+--------------------+     +-------------------+             |
|  ScreenOcrService  |<----+ UberAccessibility |             |
|   (ML Kit Engine)  |     |      Service      |             |
+---------+----------+     +-------------------+             |
          | (Recognized Text)                                |
          v                                                  |
+-----------------------------------+                        |
|  OfferTextParser & Calculator     |                        |
|        (Domain Layer)             |                        |
+-----------------+-----------------+                        |
                  | (TripEvaluation)                         |
                  v                                          |
        +-------------------+                                |
        |  OverlayManager   |--------------------------------+
        |   (UI Presenter)  |
        +---------+---------+
                  |
                  v
        +-------------------+
        |  TripRepository   |
        |  (Room Database)  |
        +-------------------+
```

## Key Architectural Decisions

### Decision 1: Event-Triggered OCR Sampling
- **Rationale**: Continuous 30/60fps video capture drains mobile battery in <2 hours and overheats modern smartphones.
- **Mechanism**: `UberAccessibilityService` acts as a zero-overhead sensor. When `com.ubercab.driver` window content changes or an offer marker appears, it signals `ScreenOcrService.requestImmediateScan()`.
- **Throttling**: If Uber is in foreground, OCR captures 1 frame every 1.4s. If Uber is in background, capture is completely paused.

### Decision 2: Bitmap Row-Padding Normalization
- **Rationale**: Hardware framebuffers on Snapdragon and Dimensity SoCs include row padding (`rowStride > pixelStride * width`). Directly copying into a bitmap without stride correction causes diagonal shearing / pixel skewing, destroying OCR accuracy.
- **Implementation**:
  ```kotlin
  val rowPadding = rowStride - pixelStride * width
  val rawBitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Config.ARGB_8888)
  rawBitmap.copyPixelsFromBuffer(buffer)
  val finalBitmap = Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
  ```

### Decision 3: In-Memory Token Lifecycle (Bypassing Intent Serialization)
- **Rationale**: On Android 14+ (API 34+), serializing the `MediaProjection` token across `Intent.putExtra()` can invalidate or detach the internal `IBinder` token.
- **Solution**: Tokens are temporarily held in companion `@Volatile` references within `ScreenOcrService` for single-session consumption.

### Decision 4: Two-Tier Overlay Permission Recovery (Xiaomi HyperOS)
- **Rationale**: Android's `Settings.canDrawOverlays` is necessary but NOT sufficient on Xiaomi devices. Xiaomi's security manager injects a secondary check (*"Display pop-up windows while running in the background"*).
- **Solution**: Catch `BadTokenException` / permission failures on `addView()`, log diagnostic details to `AppLogger`, and render an explicit guidance dialog pointing directly to the app's OS settings page.
