# November 27 feedback OCR corrections
Status: completed. Functional checks and independent/native review passed; no APK publication or device verification. Scope: defects identified in the read-only November 27 Ecuador-time feedback review.
No APK publication or feedback database updates.

## Specs
S1. Scope: user said “⁴solo revisa los del dia de ayer”. Server date established yesterday as 2026-11-27 in America/Guayaquil.
S2. Implementation authorization: user said “corrige”, referring to the reviewed incorrect fares, distances, HUD metric contamination, decimal errors, and potential double-counting. Correct demonstrated defects; distinguish legitimate offer transitions from corrupt reads.

## Tasks
T1 [S1-S2] DONE: initial regressions and independent compatibility findings corrected; five new RED probes failed then nine targeted GREEN and full 282 debug tests passed per writer. Native regex correction then passed 283 tests. Route: worker (context backstop). Commit: e196344.
T2 [S1-S2] DONE: independent verifier S1/S2 MET, 282 tests and public-API probes passed; bounded native R3-001 correction passed 283 tests; targeted validator approved and acknowledgement burned authority. Route: verifier and parent. Commit: e196344.

## Log
L1. Original request: “hola puedes revisar los feedbacks?”
L2. Scope correction: “⁴solo revisa los del dia de ayer”.
L3. Authorization: “corrige”.
L4. Read-only evidence: 52 rows on 2026-11-27 Ecuador time, all v1.0.195, 49 AUTO_OCR_DISCREPANCY and 3 VOTE_NEGATIVE. Stored candidate/Actual is not ground truth. Rows are available in /tmp/danub-feedback-review/yesterday.json.
L5. Three negative report screenshots inspected by explorer: 8fbc62f3 shows $3.93/9km/32min vs recorded $7.93/18.02km/32min; ddba088f shows $12.36/34.7km/54min vs recorded $9.13/11.4km/54min; f49e6ac4 shows $4.46/14.3km/25min vs recorded $4.46/4.57km/25min GOOD. Parent verified last screenshot: official $0.31/km vs Danub $0.98/km.
L6. Root cause hypotheses: CardBorderOverlay metric chips read by OCR; ScreenOcrService excludes only floating HUD bounds. Parser fare fallback can read rates/hourly chips or ratings; distance extraction may sum summary and legs or treat HUD minute chips as meters. No deterministic reproductions yet. Some screenshots and OCR are temporally misaligned; avoid treating every automatic discrepancy as a defect.
L7. Risk: item 3 (shared parser changes affect offers outside the three reported cases). Independent verification and native assess escalation required. No dependency, release, version bump, security flag, or Supabase changes are authorized by this work unit.
L8. Writer evidence: 4 targeted tests failed before fix (exit 1), same 4 passed afterward (exit 0), 90 focused tests and full 277 debug tests passed (exit 0). Changes: compact/hourly HUD stripping, official estimate priority, fallback fare filtering, meter noise filtering, duration alignment, radar anchors. ddba088f fare unavailable in OCR: derived estimate $12.49, not exact screenshot $12.36. Independent verification launched, including checking compatibility of new meter bounds.
L9. Initial native assess failed because untracked docs require explicit declaration; high-risk verifier plan confirmed. Native review will use explicit intended doc/task paths after verification.
L10. Independent verifier: S1 MET; S2 UNMET despite independently passing 277 tests. New differential probes found legitimate meters below50 and >=1000 discarded,quest/idle guard weakened, cropped radar and rate-only valid offers rejected. Worker continuation authorized within original scope with contextual meter-noise filtering and narrower anchor logic; pre-existing unrelated hyphen fare issue excluded. Verification scratch evidence: /tmp/gpMWFeFL/gaOgNgHr/tmp.tcGta7SXPr.
