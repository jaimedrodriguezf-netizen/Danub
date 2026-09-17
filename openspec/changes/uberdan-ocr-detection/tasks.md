# Tasks: UberDan OCR Detection & Overlay Pipeline

## Phase 1: Rebranding to UberDan
- [x] 1.1 Update `strings.xml` (`app_name` to `UberDan`, update service names).
- [x] 1.2 Update `settings.gradle.kts` (`rootProject.name = "UberDan"`).
- [x] 1.3 Update `activity_main.xml` title and dialog references to `UberDan`.
- [x] 1.4 Update `dist/index.html` download page with `UberDan` branding.

## Phase 2: Memory & Context Persistence (Engram)
- [x] 2.1 Set up `Engram` integration and verify CLI persistence (`engram save`).
- [x] 2.2 Record architectural pivot to SDD and rebranding in Engram memory.

## Phase 3: ML Kit OCR Engine & Lifecycle Stability
- [x] 3.1 Create `UberProfitApplication` with global crash handler and `MlKitContext` pre-initialization.
- [x] 3.2 Register `UberProfitApplication` in `AndroidManifest.xml`.
- [x] 3.3 Safe lazy initialization of `TextRecognizer` inside `ScreenOcrService.onCreate()`.
- [x] 3.4 In-memory transfer of `MediaProjection` token to prevent Android 14 Binder invalidation.

## Phase 4: Overlay & Xiaomi HyperOS Integration
- [x] 4.1 Update `OverlayManager` with explicit `AppLogger` diagnostics on `windowManager.addView()` success/failure.
- [x] 4.2 Expose `isHudAttached` state to consumers.
- [x] 4.3 Add Xiaomi HyperOS guidance dialog in `MainActivity` when clicking "Ventana Flotante" or "Activar Asistente".
- [x] 4.4 Explicitly invoke `ensureHudAttached()` when `ScreenOcrService` starts.
- [x] 4.5 Position HUD with DP density scaling (x=16dp, y=140dp) to avoid camera notch / status bar clipping on high-DPI displays.
- [x] 4.6 Fix OCR throttling in `ScreenOcrService`: remove blocking dependency on `isUberActive`, trigger immediate scan on start, and log periodic frame diagnostics.
- [x] 4.7 Add on-demand test button "📸 Probar Escaneo OCR Ahora" and "🎯 Recentrar Ventana Flotante" in `MainActivity` with live feedback dialog.

## Phase 5: Verification & End-to-End Build
- [x] 5.1 Run test suite: `./gradlew testDebugUnitTest`.
- [x] 5.2 Build APK: `./gradlew assembleDebug` (auto-versioned to v1.0.24).
- [ ] 5.3 User verification on physical Xiaomi 2412DPC0AG with HyperOS background pop-up permission enabled.
