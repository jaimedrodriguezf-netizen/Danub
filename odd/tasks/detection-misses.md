# Detection misses: offers and trips
Repair the four root causes of missed offer and completed-trip detection found in the read-only audit. No new features.

## Specs

- S1: "el dia de ayer la aplicaion no detectaba nada de v8ajes unos si otros no pued3s revisar"
- S2: "haz las 4"

## Tasks

- D1 — [S1,S2] Accessibility offer path records the offer for the trip state machine and the private history pin; commit pending.
- D2 — [S1,S2] External overlay dismissal releases the stabilizer and active-offer throttle so a following similar card is detected; commit pending.
- D3 — [S1,S2] Trip state machine never locks out the next trip and never merges or discards activity shorter than the completion thresholds; commit pending.
- D4 — [S1,S2] Completion screens are not classified as offers, and cropped or HUD-overlapped card lines are not silently rejected; commit pending.

## Log

L1 — "el dia de ayer la aplicaion no detectaba nada de v8ajes unos si otros no pued3s revisar"; the user chose "Las dos cosas a la vez" when asked where the misses appeared, then "haz las 4".

L2 — Audit evidence (read-only, HEAD dc70ce2):
1. `UberAccessibilityService.kt:213-215,644-672` shows the HUD without calling `stateMachine.onOfferDetected` or the history publish; both exist only at `ScreenOcrService.kt:601,620-622`. Such a trip later routes to the legacy public table with `estimated_pay = 0` and `profit_category = 'UNKNOWN'`. Real data: 2 of 20 legacy completed trips today carry that signature; yesterday had 2 legacy rows total.
2. `OfferStabilizer.kt:118-133` keeps returning `Retain` for a similar card while refreshing its window; external dismissals at `UberAccessibilityService.kt:508,521-527,552-558,146-158` clear only the overlay, so the next similar card is never shown, and `OcrThrottlePolicy.isOfferActive` stays true.
3. `UberTripStateMachine.kt:58-61` refuses in-trip from `TRIP_COMPLETED`; `:65` requires `IN_TRIP`; `:77-90,111-127` do nothing when elapsed is under 45 s (with offer) or 120 s (without), merging or losing trips.
4. `ScreenOcrService.kt:697-712` tests `hasTripMarker` before `isCompletedScreen`, so a summary screen showing `UberX` is treated as an offer; `OfferCardAnchorValidator.kt:68-180` rejects cards with a lost fare glyph or cropped `Aceptar`; `ScreenRoiCalculator.kt:20-30` plus the HUD bounds drop at `ScreenOcrService.kt:361-383,405-411` remove the fare line.

L3 — No backfill of previously missed trips; the in-memory logger cannot recover yesterday. Each task must preserve existing HUD behaviour, legacy public analytics writes for genuinely unbound trips, and the private-history ownership rules. No publishing without a separate decision.
