# November 27 Feedback OCR Corrections

## Overview
This document records the investigation, root causes, and targeted corrections for driver feedback defects observed on November 27, 2026 (America/Guayaquil time) in Danub v1.0.195 (Build 196).

## Scope & Reported Cases
User directive: *"⁴solo revisa los del dia de ayer"* followed by *"corrige"*.
Analysis of `/tmp/danub-feedback-review/yesterday.json` identified three negative reports and 49 automatic discrepancy reports. Three primary manual reports exhibited concrete metric corruption:

1. **Report `8fbc62f3`** (Screenshot: $3.93, 9.0 km, 32 min vs DB: $7.93, 18.02 km, 32 min):
   - **Defect**: Fare inflated to $7.93; distance doubled/corrupted to 18.02 km.
   - **Root Cause**:
     - Raw OCR captured Danub's HUD overlay chips (`$10.84/h`, `$0.44/km`, `0.0k 20m`) and background promo description text (`tendido superficial de hasta 20 m`, `Cobre (hasta 20 m)`).
     - Isolated meter mentions (`20 m`) were converted to `0.02 km` and parsed as trip legs (`d0 = 0.02`), shifting leg ordering and causing the parser to sum summary distance (9.0 km) with individual legs (5.8 km + 3.2 km = 9.0 km) into 18.02 km.
     - The pay sanity check calculated `expectedPay = 18.04 * 0.44 = 7.94`, overwriting the explicit $3.93 fare.
   - **Fix**: Stripped HUD compact chips (`0.0k 20m`) and hourly rates. Used contextual exclusion (`nonTripMeterSpecRegex` for `hasta ... m`) rather than numeric meter bounds so legitimate driving meter distances (`< 50m` and `>= 1000m`) remain intact. Reconciled legs (5.8 km + 3.2 km = 9.0 km) and summary (9.0 km, 32 min), recovering the true $3.93 fare.

2. **Report `ddba088f`** (Screenshot: $12.36, 34.7 km, 54 min vs DB: $9.13, 11.4 km, 54 min):
   - **Defect**: Fare fabricated as $9.13; distance corrupted to 11.4 km.
   - **Root Cause**:
     - Real fare ($12.36) was obscured/cut off in OCR. Fallback pay extraction lacked hourly/unit-rate exclusions and picked up `9.13` from Danub's HUD hourly rate chip (`$9.13/h`).
     - Summary line had duration missing/cut off (`min 34.7 km -$0.36/km est.`), producing 3 distances (`[34.7, 4.9, 29.8]`) but only 2 durations (`[13, 41]`). `sanitizeDistances` blindly paired total distance (34.7 km) against pickup duration (13 min), calculating an unrealistic 160 km/h speed and dividing distances by 10 to yield 11.4 km.
   - **Fix**: Excluded hourly rates (`$/h`), unit rates (`$/km`, `$/krm`), ratings, and surge bonuses from fallback candidate pay. Aligned durations when distances contain `[total, leg1, leg2]` but durations only contain `[leg1Dur, leg2Dur]`. Recovered total distance (34.7 km), duration (54 min), and an estimated fare of $12.49 via the valid Uber rate estimate (`$0.36/km * 34.7 km`), approximating the screenshot's $12.36 without fabricating hourly/rate metrics (exact $12.36 is absent from obscured OCR).

3. **Report `f49e6ac4`** (Screenshot: $4.46, 14.3 km, 25 min vs DB: $4.46, 4.57 km / 2.0 km, 25 min):
   - **Defect**: Official rate was $0.31/km; Danub displayed $0.98/km because distance was corrupted to 4.57 km / 2.0 km.
   - **Root Cause**:
     - Danub HUD overlay chip `0.8k 4m $0.98/km` at top of screen was parsed first. `unitRateExtractionRegex` grabbed `$0.98/km` instead of Uber's actual rate estimate (`$0.31/km est.`).
     - `4m` was parsed as 4 meters and misconverted to 4.0 km (due to `num < 15.0 -> num` bug).
     - Distance and pay sanity checks evaluated fare against $0.98/km, destroying metric coherence.
   - **Fix**: Added `uberEstimatedRateRegex` (explicit `est.`/`estimado`) and `summaryLineRateRegex` (`<dist> km • $<rate>/km`) prioritizing official summary rates over standalone HUD chips even if `est.` is cropped. Stripped compact HUD chips (`0.8k 4m`). Retained legitimate summary (14.3 km, 25 min) and legs (1.1 km, 13.2 km) with correct fare ($4.46) and rate ($0.31/km).

4. **Non-Offer Radar Screens (`c3ae4a70`, `f4d4e36e`)**:
   - **Defect**: Radar/navigation map screens with only Danub overlay currency (`$0.26/km`, `$2.89/h`) and map traffic bubbles (`1-6 min`) were falsely recognized as active offer cards.
   - **Root Cause**: `incomingRequestRegex` matched `solicitud de viaje` in `Radar de solicitud de viaje`. The presence of Danub HUD currency satisfied Rule 4 in `OfferCardAnchorValidator`.
   - **Fix**: Preserved existing quest/challenge/idle guards and rate-only offer detection (including offers whose only currency token is `$/km` with or without `(estimado)`). Excluded `Radar de solicitud de viaje` from `incomingRequestRegex`, stripped compact HUD chips, hourly rates, and map traffic ranges, and required both full trip metrics and non-overlay currency (fare or `est.` rate) for unbadged radar frames while keeping cropped real radar cards valid.

## Verification
- Reproductions and compatibility probes added to `OfferTextParserTest` and `OfferCardAnchorValidatorTest`.
- All 4 initial Nov 27 tests and 5 verifier compatibility regression probes verified RED before fixes and GREEN after bounded changes.
- Full suite of 282 debug unit tests across 23 test suites passes cleanly with 0 regressions.
