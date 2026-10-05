# Feature: Fix Promo/Quest Cards, Earnings History Screens & Two-Digit OCR Normalization

## Context
Forensic analysis of production data across 126 offers identified three specific edge cases:
1. Trip ID 55: An in-app challenge card ("Completa 5 solicitud... ganancia adicional de $22... PROMOCIÓN VER DETALLES") was parsed as a $22.00 ride with an unrealistic $186/h rate.
2. Trips ID 63 & 64: Driver opened Uber's "Historial de ganancias" / "Selector de fecha" screen to check past earnings, and OCR parsed it as incoming trip offers.
3. Trip ID 115: A $11.88 fare was OCR-read as "$1l.88" (digit 1 followed by letter l). The regex chopped off at the letter and parsed pay as $1.00 instead of $11.88.

## Tasks
- [ ] Task 1: Update `OfferCardAnchorValidator.kt` to reject promo/quest cards lacking trip action buttons and reject driver earnings history screens.
- [ ] Task 2: Update `OfferTextParser.kt` to normalize OCR letters (`l`, `I`, `|`, `!`) in multi-digit fares (e.g. `$1l.88` -> `$11.88`).
- [ ] Task 3: Add TDD unit regression tests in `OfferCardAnchorValidatorTest.kt` and `OfferTextParserTest.kt`.
- [ ] Task 4: Run full test suite `./gradlew testDebugUnitTest`, assemble APK `v1.0.127 (Build 128)`, and publish to GitHub Releases via `github-apk-release` skill.
