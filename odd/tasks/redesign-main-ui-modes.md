# Feature: Redesign Main UI with Rendimiento, Velocidad and Destino Modes

Redesign Danub's main operational interface inspired by the reference driver assistant layout (DrvBot v3.1.7).
Provides a streamlined master activation card, 3-mode operational selector (Rendimiento, Velocidad, Destino),
contextual mode controls, and a 4-tab bottom navigation structure while preserving existing OCR and calculation engines.

## Specs

- **S1**: Implement driver-centric UI layout fulfilling user request verbatim: "necesito que la interzas sea así que contenga rendimiento velocidad y destino" based on the DrvBot reference screenshot.
- **S2**: Header section: App title "Danub", build version chip, quick-access "Ajustes" button on top right, and help question dialog.
- **S3**: Main Bot/Assistant Activation Card:
  - Visual status indicator: "🟡 TOCA PARA ACTIVAR" (amber) / "🟢 BOT ACTIVADO" (green) / "⚠️ SE REQUIEREN PERMISOS" (red).
  - Prominent status heading: "BOT DESACTIVADO" / "BOT ACTIVADO".
  - Subtext detailing permission requirements (overlay, accessibility, media projection capture).
  - Full-width rounded primary button: "Activar bot" (accent color) / "Detener bot" (red).
- **S4**: "Modo de uso" 3-Mode Selector:
  - Three distinct mode pills: "Rendimiento", "Velocidad", "Destino".
  - Selected mode styled with prominent fill and border, unselected modes muted with outline.
  - Explanatory caption dynamically changing with the selected mode:
    - Destino: "Solo carreras que te acerquen a tu destino y cumplan tus límites."
    - Rendimiento: "Solo carreras de alta rentabilidad ($/km y $/h) que superen tus márgenes."
    - Velocidad: "Carreras con recogida rápida y trayecto corto para rotar sin esperas."
  - Persistent state in SharedPreferences under key `key_operation_mode` ("RENDIMIENTO", "VELOCIDAD", "DESTINO").
- **S5**: Contextual Mode Configuration Cards:
  - Destino card: "Seleccionar destino" dropdown with stored destinations (Casa, Trabajo, Centro, etc.) and "Distancia máxima de desvío" selector (km).
  - Rendimiento card: minimum $/km and minimum $/h net profitability thresholds.
  - Velocidad card: maximum pickup duration (min) and maximum pickup distance (km).
- **S6**: 4-Tab Bottom Navigation Bar:
  - Tab 1: Inicio (main operational screen with activation card, modes, and daily shift goal).
  - Tab 2: Filtros (vehicle fuel/wear cost calculator and detailed rate settings).
  - Tab 3: Zonas y Destinos (management of safe Quito zones, danger zones, and saved destination points).
  - Tab 4: Soporte (feedback submission, diagnostics, HUD guide).
- **S7**: Safety & Continuity:
  - Preserve 100% of existing functionality: `ScreenOcrService`, `OverlayManager`, `SafetySecurityGuard`, `ProfitabilityCalculator`, `TripDao`, and daily shift goal ($60 net/day).
  - All unit test suites must compile and pass cleanly.
- **S8**: Rendimiento Mode Controls (Verbatim user feedback report d9a698bb-b601-491d-9677-80f2e7415e43):
  - Description: "Optimiza tus kilómetros"
  - Slider 1: "Precio objetivo ?" with dynamic green label (e.g. "$0.70/km").
  - Slider 2: "Distancia máxima de recogida ?" with dynamic green label (e.g. "1.5 km (recomendado)").
  - Slider 3: "Distancia máxima del viaje ?" with dynamic green label (e.g. "Sin límite (recomendado)").

## Tasks

- [x] T1 (S1, S4, S5): Create `OperationMode` enum/domain model, preference helper, and unit tests for mode validation and default configurations. | Route: inline | Commit: verified
- [x] T2 (S2, S3, S4, S5, S6): Create drawables and update `activity_main.xml` and `bottom_nav_menu.xml` with header, activation card, 3-mode selector, contextual cards, and 4-tab navigation. | Route: inline | Commit: verified
- [x] T3 (S2, S3, S4, S5, S6, S7): Wire up `MainActivity.kt`: bind activation card, 3-mode selector click handlers, contextual visibility toggling, destination persistence, and bottom navigation routing. | Route: inline | Commit: verified
- [x] T4 (S7): Run unit test suite, verify compilation and tests pass, and assemble debug APK if required. | Route: inline | Commit: verified
- [x] T5 (S8): Implement Rendimiento SeekBars (Precio objetivo, Distancia recogida, Distancia viaje), wire persistence and test. | Route: inline | Commit: verified

## Log

- L1: User request: "necesito que la interzas sea así que contenga rendimiento velocidad y destino" with DrvBot v3.1.7 reference screenshot attached in Supabase feedback report fa86844b-61fe-47c8-bf3e-53207d8eb6de.
- L2: User authorized implementation: "si dale".
- L3: User request: "esto es lo que necesito en el modo rendimiento" with screenshot in report d9a698bb-b601-491d-9677-80f2e7415e43.
