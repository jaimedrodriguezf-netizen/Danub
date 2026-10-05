# Feature: Clean UI Architecture Refactor (3 Tabs)

## Context
Driver requested a professional, clean interface removing clutter, developer scaffolding, and unneeded fields:
1. Replace the 1600+ line monolithic scrollview with a clean 3-tab layout:
   - Tab 1: **Turno** (Hero shift card, $60 goal, Uber comparison, live tactical tip, quick odometer/fuel card, and completed trips list).
   - Tab 2: **Zonas & Seguridad** (Turbo+ exclusive mode switch, cash/stops toggles, and organized sector zones).
   - Tab 3: **Ajustes & Vehículo** (Car operating costs $3.21/gal & L/100km, discreet cloud sync status, feedback reporting, and collapsible developer logs/tools).
2. Remove exposed Supabase URL and API Key inputs from the UI (relying on pre-configured constants).
3. Move raw logs and debug test buttons into collapsible diagnostic sections.
4. Replace lengthy HUD text manuals with a quick Help dialog `(?)`.

## Tasks
- [x] Task 1: Create Bottom Navigation drawables (`ic_flag_dashboard.xml`, `ic_shield_security.xml`) and menu resource `bottom_nav_menu.xml`.
- [x] Task 2: Restructure `activity_main.xml` into 3 clean tabs (`layoutTabTurno`, `layoutTabZonas`, `layoutTabAjustes`) with `BottomNavigationView`, removing raw API key inputs and monolithic text clutter.
- [x] Task 3: Refactor `MainActivity.kt` to bind tab navigation, remove dead credential input handlers, and wire the clean layout.
- [x] Task 4: Run `./gradlew testDebugUnitTest` and assemble APK, verifying 0 regressions and clean build.

## Evidence & Verification
- Commit: `0af0143` on branch `feat/clean-ui-refactor-3-tabs`
- Unit Tests: 226/226 passed in `:app:testDebugUnitTest`.
- APK Build: Successfully assembled `v1.0.132 (Build 133)` in `dist/danub.apk`.
