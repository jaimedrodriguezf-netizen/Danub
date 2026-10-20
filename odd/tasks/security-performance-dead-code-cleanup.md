# Feature: Security, Performance and Dead Code Cleanup

Cleanup dead code, eliminate hardcoded values, apply Android security hardening (RLS, allowBackup, accessibility package scoping), and optimize memory allocation in OCR pipeline.

## Specs

- **S1**: Android Security Hardening:
  - Disable ADB backup (`android:allowBackup="false"` in `AndroidManifest.xml`).
  - Restrict Accessibility service package scope to Uber Driver and SystemUI in `accessibility_service_config.xml` to protect user privacy and eliminate cross-app IPC overhead.
- **S2**: Memory & OCR Pipeline Optimization:
  - Streamline `ScreenOcrService.imageToBitmap` to eliminate redundant intermediate Bitmap allocations and reduce GC pressure.
- **S3**: Eliminate Dead Trip/Shift Recording Code:
  - Remove dead UI code in `MainActivity.kt` related to daily shift tracking, odometer logging, and trip history list.
  - Remove dead XML layout elements (`cardDailyShift`, `cardOdometerFuel`) from `activity_main.xml`.
  - Disable background periodic sync worker for trips in `TripRepository.kt`.
- **S4**: Verification & Continuity:
  - All existing unit tests must pass 100%.
  - App must compile cleanly and assemble release APK.

## Tasks

- [x] T1 (S1): Apply Android security hardening in `AndroidManifest.xml` (`allowBackup="false"`) and `accessibility_service_config.xml` (package scoping). | Route: inline | Commit: verified
- [x] T2 (S2): Optimize Bitmap creation pipeline in `ScreenOcrService.kt` to prevent memory churn. | Route: inline | Commit: verified
- [x] T3 (S3): Remove dead shift/odometer code from `MainActivity.kt` and dead layout views from `activity_main.xml`. Cancel trip sync worker in `TripRepository.kt`. | Route: inline | Commit: verified
- [x] T4 (S4): Run unit tests, assemble APK, and verify. | Route: inline | Commit: verified

## Log

- L1: User request: "quiero que hagas revision de la raiz de app buscando vulneravilidsdes, rendimiento y escalabilidsd... y elmina codigo muerto ybhaaedcoreado".
