# Proposal: Robust Screen Offer Detection & Overlay Engine for UberDan

## Problem Statement
The application previously attempted to intercept Uber Driver ride offers through:
1. **NotificationListenerService (`StatusBarNotification`)**: In Uber Driver, trip offers do NOT transmit fare, distance, and destination in Android notification extras. Status bar notifications arrive with empty text (`''`) or silent keep-alives.
2. **AccessibilityService (`AccessibilityNodeInfo`)**: Uber Driver explicitly suppresses or obfuscates its accessibility tree on offer cards (using Compose/Canvas without accessible node labels), preventing view-tree scraping.
3. **Xiaomi HyperOS Security Interceptions**: On Xiaomi devices (Android 14-16 / HyperOS), standard Android `TYPE_APPLICATION_OVERLAY` windows are blocked unless an OEM-specific permission (*"Mostrar ventanas emergentes mientras se ejecuta en segundo plano"*) is granted, and `MediaProjection` requires strict token lifecycle management without binder parceling.

## Proposed Solution
Establish an industrial-grade, decoupled pipeline named **UberDan OCR & Overlay Pipeline**:
1. **Event-Driven Optical Character Recognition (OCR)**:
   - Use Android `MediaProjection` to acquire screen frames without continuous battery drain (hybrid sampling: 1 frame upon window change or every 1.4s when Uber is foreground).
   - Process bitmaps locally via **Google ML Kit Text Recognition** (100% offline, on-device, ~40-60ms latency).
   - Feed recognized text to the existing, battle-tested `OfferTextParser`.
2. **Resilient Window Overlay (HUD)**:
   - Handle Android 14+ `TYPE_APPLICATION_OVERLAY` lifecycle.
   - Detect and guide Xiaomi HyperOS OEM restrictions (`MIUI Other Permissions`) with interactive fallback dialogs.
3. **Application Identity & Persistence**:
   - Rebrand the application and services cleanly to **UberDan**.
   - Use `Engram` to persist architecture decisions, hardware quirks, and operational knowledge across sessions.

## Scope & Non-Goals
- **In Scope:** Screen capture via `MediaProjection`, ML Kit OCR, offer evaluation overlay, Xiaomi HyperOS guidance, in-app live logging, project rebranding to UberDan.
- **Non-Goals:** Auto-clicking/auto-accepting trips (strictly passive decision assistant to avoid TOS risk), reverse engineering Uber's private encrypted network protocols.

## Rollback Plan
If `MediaProjection` is denied by the user, the app falls back gracefully to `UberAccessibilityService` and passive monitoring without crashing.
