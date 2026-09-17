# Specification: Offer Detection & HUD Overlay (UberDan)

## Overview
Defines the functional requirements and edge cases for optical offer extraction, HUD overlay attachment, and error resilience on Android 14+ / Xiaomi HyperOS.

## Requirements & Scenarios

### Requirement 1: Optical Screen Frame Analysis
The system SHALL capture screen frames via `MediaProjection` and extract textual tokens using Google ML Kit Text Recognition without crashing the host process.

#### Scenario 1.1: Successful OCR Offer Extraction
- **GIVEN** `ScreenOcrService` is running in foreground with valid `MediaProjection` token
- **WHEN** Uber Driver displays a ride offer containing fare, distance, and duration
- **THEN** The system MUST acquire the latest image buffer within 100ms
- **AND** The bitmap row stride padding MUST be properly handled without pixel skew
- **AND** Google ML Kit MUST extract the visible text strings
- **AND** `OfferTextParser` MUST parse fare, pickup km, dropoff km, and duration
- **AND** The net profitability verdict MUST be emitted to `OverlayManager` with source badge `"OCR"`.

#### Scenario 1.2: Idle / Non-Offer Screen Suppression
- **GIVEN** Uber Driver is showing the home screen or idle searching banner ("Agenda de solicitud de viaje", "Estás desconectado")
- **WHEN** The OCR frame is processed
- **THEN** The parser MUST NOT produce a false-positive trip calculation
- **AND** The system MUST update the driver status to `🔴 DESCONECTADO` or `🟢 EN LÍNEA` without showing trip metrics.

### Requirement 2: Resilient Overlay Attachment (Xiaomi HyperOS)
The system SHALL display the floating HUD overlay over other applications and handle OEM-specific window permission failures gracefully.

#### Scenario 2.1: Standard Overlay Attachment
- **GIVEN** `Settings.canDrawOverlays` is granted
- **AND** OEM background pop-up permission is allowed
- **WHEN** `OverlayManager.ensureHudAttached()` is invoked
- **THEN** `WindowManager.addView` MUST attach the HUD view
- **AND** `isHudAttached` MUST be set to true
- **AND** An informational log MUST be recorded in `AppLogger`.

#### Scenario 2.2: Xiaomi Background Pop-up Block
- **GIVEN** `Settings.canDrawOverlays` is granted by Android
- **BUT** Xiaomi HyperOS blocks `TYPE_APPLICATION_OVERLAY` due to missing "Mostrar ventanas emergentes mientras se ejecuta en segundo plano"
- **WHEN** The user taps "Activar Asistente Flotante Permanente" in `MainActivity`
- **THEN** The system MUST NOT crash with an uncaught `BadTokenException`
- **AND** An explicit dialog MUST appear explaining the exact 3-step Xiaomi permission path
- **AND** A direct button MUST route the user to the app's OS details settings.

### Requirement 3: Process Lifecycle & Crash Isolation
The system SHALL isolate background service initialization errors from the user interface.

#### Scenario 3.1: ML Kit Pre-Initialization
- **GIVEN** The app process starts
- **WHEN** `UberProfitApplication.onCreate()` executes
- **THEN** `MlKitContext.initializeIfNeeded(this)` MUST be invoked before any service instantiation
- **AND** Any unexpected runtime exception MUST be recorded into `AppLogger` rather than terminating the process silently.

### Requirement 4: On-Demand Verification & High-Visibility Overlay
The system SHALL provide immediate verifiable feedback when OCR runs and render a high-contrast floating HUD.

#### Scenario 4.1: Immediate Scan on Activation
- **GIVEN** User grants screen capture permission
- **WHEN** `ScreenOcrService` starts
- **THEN** An initial OCR frame MUST be captured immediately without waiting for Uber to trigger an event
- **AND** A log entry confirming the character count MUST be written to `AppLogger`.

#### Scenario 4.2: High-Contrast Floating HUD
- **GIVEN** The HUD overlay is displayed on screen
- **WHEN** Rendered over any dark or light background
- **THEN** The HUD MUST feature a high-contrast vibrant border (#10B981) and DP-scaled top offset (>= 120dp) to avoid status bar/camera notch clipping.
