# Tasks: Offer Card Anchor & Bonus Parsing

## Phase 1: Strict TDD - OfferCardAnchorValidator
- [x] 1.1 Create `OfferCardAnchorValidatorTest.kt` with test cases:
  - Test accepting offer text with "Aceptar" or "Me interesa".
  - Test rejecting idle map text with "Estás conectado", surge bubble "+$1.10", and points "882/1000".
  - Test accepting Uber Priority offer with "+$0.34 por inicio de viaje" and "Me interesa".
  - Test rejecting non-offer menu / agenda screens.
- [x] 1.2 Implement `OfferCardAnchorValidator.kt` in `domain` package to make all tests green.

## Phase 2: Strict TDD - Bonus & Surge Line Parsing in OfferTextParser
- [x] 2.1 Add unit test in `OfferTextParserTest.kt` where primary fare `$1.56` has plain `1.56` (no `$`) alongside `+$0.34 por inicio de viaje` to verify `$1.56` is selected.
- [x] 2.2 Update `OfferTextParser.kt` to strip or separate surge bonus lines from primary pay candidate resolution.
- [x] 2.3 Verify all unit tests pass: `./gradlew testDebugUnitTest`.

## Phase 3: Accessibility Service Hardening
- [x] 3.1 Update `UberAccessibilityService.kt`:
  - Add `"me interesa"` and `"priority"` to offer search markers.
  - Eliminate `card ?: root` fallback; return `null` when no card is found.
  - Wire `OfferCardAnchorValidator` before triggering OCR or overlay evaluations.

## Phase 4: End-to-End Build & Review (RDD)
- [x] 4.1 Run complete test suite: `./gradlew testDebugUnitTest`.
- [x] 4.2 Assemble release/debug build: `./gradlew assembleDebug` (v1.0.30).
- [x] 4.3 Save memory observation to Engram.
- [x] 4.4 Deliver updated APK to user for on-device confirmation.
