# Uber background capture test release
Objective: repair Android test dependency and publish a phone-test APK. Branch: fix/uber-background-capture-release.
Delivery: single release, <100 forecast authored lines excluding generated outputs; strategy ask-on-risk. Checks: Gradle JVM tests, Android-test compilation, debug APK; device validation by user after download.

## Specs
S1. "si, y ya sabes que las subo a github par hacer prueba en mi telefono" — acceptance of the immediately preceding proposal: "¿querés que corrija esa dependencia para preparar la prueba en tu celular?"; publish the APK on GitHub for phone testing.
S2. "si me gustaria por ahora que detecte cuano este en otras aplicaciones y si a futuro quiero que tambien lea lo de indrive pero eso lo planificamos depues" — preserve the existing Uber capture change; inDrive is deferred.

## Tasks
T1 | S1-S2 | route gentle-ai-worker (context backstop) | done | Corrected Espresso group only, version 3.5.1 unchanged; JVM 253/253 and Android-test compilation passed, Gradle exit 0; commit f1255006f8ca04ac6e2d0a22ec124bf06256dd29.
T2 | S1-S2 | route parent + gentle-ai-verify | done | Gradle build exit 0: v1.0.194 build 195. Parent JVM/tests compilation exit 0, 253/253. Independent verifier: S1-S2 met, no blockers; native dependency review approved/acknowledged review-8361eaeecd888e8b.
T3 | S1-S2 | route parent | in_progress | Commit explicit release paths, push release branch/tag, publish one versioned APK to GitHub Releases, verify download URL; commit pending.

## Log
L1. User request verbatim: "si, y ya sabes que las subo a github par hacer prueba en mi telefono"
L2. Prior user scope verbatim: "si me gustaria por ahora que detecte cuano este en otras aplicaciones y si a futuro quiero que tambien lea lo de indrive pero eso lo planificamos depues"
L3. Baseline e658b566cce839b879da02e11acc6e8ef76d0d24. Existing task-owned edits: MainActivity full-display capture and docs/uber-offers-over-other-apps.md. 253 JVM tests passed; independent verification met 7 requirements; native review review-c8bca234cf676816 approved and acknowledged. No connected device. Android-test compilation previously failed on androidx.test:espresso:espresso-core:3.5.1. User now authorizes prerequisite repair and GitHub APK publishing; prior failed attempt remains recorded and a new verification attempt is explicitly requested.
L4. No children active: prior verifier completed. Configured explorer unavailable earlier; no retry. Known one-line dependency repair is understood; worker handles bounded implementation/checks, not discovery. No live-device success claimed. Release runbook: .agents/skills/github-apk-release/SKILL.md. Preserve all task-owned existing edits; no broad staging or destructive Git operations. Branch push/tag instead of an unrequested merge to main.
L5. T1 worker completed one-line coordinate fix; combined Gradle check exit 0 in 17s. Parent final spot check exit 0 in 4s; 253 tests, zero failures/errors/skips. Initial Android-test compilation failure is resolved. Capture commit e8f0eecef6afd171bbbd5ab50bd9ec5ea805662c; dependency commit f1255006f8ca04ac6e2d0a22ec124bf06256dd29. Native dependency review approved and acknowledged; earlier capture review remains approved.
L6. assembleDebug ran once, exit 0 in 33s, auto-incremented exactly to v1.0.194 build 195. Independent verifier found source APK and dist APK identical, 7,756,211 bytes, version badge consistent, no runtime Espresso entries. Device E2E remains unverified by design; APK cryptographic signature check unavailable via apksigner on host, not claimed. GitHub origin/main remains baseline; publish release branch/tag without merging main.
