# Preserve Uber offer results above other apps
Objective: correct premature cross-app offer dismissal and publish a phone-test APK. Branch: fix/floating-uber-offer-dismissal.
Delivery: one release, forecast <200 authored lines excluding generated APK; ask-on-risk. Checks: regression RED/GREEN, JVM suite, Android-test compilation, APK build and authenticated release download.

## Specs
S1. "el lector si esta leyendo y si esta detectanto el viaje cuando estoy en otra app pero solo aparece por medio segundo revisa" — reproduce the false-absence decision in a regression test before correcting it.
S2. "si dale" — acceptance of the concrete proposal: "La corrección es comprobar también las ventanas flotantes antes de borrar el resultado, no simplemente alargar el temporizador. ¿Lo corrijo y publico otro APK para probarlo?"

## Tasks
T1 | S1-S2 | route gentle-ai-worker (context backstop) | done | Behavioral RED observed (8 tests,1 failed), then GREEN8/8; full JVM suite and Android-test compilation exit0. Production aggregation now requires complete absence; commit pending.
T2 | S1-S2 | route parent + gentle-ai-verify | in_progress | Targeted independent recheck of partial-scan correction, native review as due, parent checks, APK build/integrity; commit pending.
T3 | S2 | route parent | pending | Commit release artifacts, publish one versioned APK on GitHub and verify authenticated download; commit pending.

## Log
L1. Original incident: "salio la notificacion pero no salio los alculos ni nada revisa"
L2. Clarification: "el lector si esta leyendo y si esta detectanto el viaje cuando estoy en otra app pero solo aparece por medio segundo revisa"
L3. Implementation and APK approval: "si dale" (in direct response to the S2 proposal).
L4. Baseline bab542c48888ca0ca09c9da13cde7c4f1987b23f, released APK v1.0.194 Build195. Read-only diagnosis: UberAccessibilityService watchdog scans only rootInActiveWindow every400ms and clears after2 missing checks; delayed click similarly checks only active root after150ms. showOfferEvaluation starts watchdog. Source-level failure found; exact device incident not yet reproduced. Prior explorer failed provider_unavailable; user separately authorized completed bounded local review, then implementation.
L5. Preserve existing timing and dismissal when a card truly disappears; do not replace verification with longer timers. Keep actual Uber offer matching, offline/consent behavior and inDrive scope unchanged. Parent authorizes tests/build/release, not unrelated changes or destructive maintenance. Repository private; anonymous downloads404 are expected; use authenticated asset download. Release runbook .agents/skills/github-apk-release/SKILL.md. No connected device, so release is for user phone testing; do not claim on-device validation. Risk: item4, delayed-click/watchdog decisions may clear a current offer asynchronously.
L6. Initial worker changed window collector, policy, tests and docs; focused 5 tests, existing evaluator 8 tests and full JVM/Android compilation reported exit0. RED was missing-class compilation, not yet proof of old behavioral failure. Parent structural spot check flagged incomplete scans potentially marked available if unrelated active root exists; independent verifier mwm4i23w-7-7w35 is consolidating blockers. T1 stays in progress; no packaging or publication yet.
L7. Independent verifier initial run reported no blockers and tests passed, but its partial-inspection rationale is rejected on a concrete counterexample: an inspected Maps root plus failed Uber-window query yields false absence, and the click callback has only one150ms check (no two-check guard). Parent dispatched ONE corrective batch mwm4oucl-8-ulcm to retain results on incomplete scans and add a behavioral RED/GREEN regression through production aggregation. This is not a new full verification sweep or a timer increase. T1 remains incomplete until corrected checks observed.
L8. Corrective batch completed: pure callback-based CARD_FOUND/NO_CARD/UNAVAILABLE aggregation used by both dismissal paths. Behavioral RED AssertionError at policy test line35 (8 tests,1 failed) for third-party NO_CARD + floating UNAVAILABLE; GREEN8/8. Combined JVM and Android compile exit0. Existing timers unchanged. T1 complete, T2 targeted recheck starts; on-device validation remains unavailable.
