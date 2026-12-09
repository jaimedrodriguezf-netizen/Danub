# Driver history Excel export
Resumed from `f9294a7`; the previous uncommitted checkout and task file are unavailable. The source scope is the app; no publication or production database changes.

## Specs

- S1: "csv no fui claro es xlsx"
- S2: "haubquw haver uma exportscion de viajes oferta y viajes aceptado de con todos los dsros para ser analizsdod booters extras todo"
- S3: "y los tiempos yeso eso dsme mas detallado porfsvor todas las columnas"
- S4: "me refiero a la aplicacion el excel debe descaragr desde la app"
- S5: "ok dale" (authorization against the three pending items quoted at L1).
- S6: "mejor construye todo y probamos depues todo una sola"
- S7: "pero agrega cosola a la app para yo p9der copiar y pegat porwue nonpuedo conevtar un telefono por usb esroybusando tailscale"

## Tasks

- T1 — [S1–S5] Durable capture and snapshot export foundations; `6f8fc18` and `797de8b`; done.
- T2 — [S2,S5] Account session and owner-bound capture integration into Android; controller `3eee446`, private sync `2c6473e`, Android storage `51a66a9`; capture wiring `1eaad3d`; automated verification complete; device Keystore and reconnect in T4; in progress.
- T3 — [S1–S6] Integrate account and XLSX download in-app and build one local test APK; `d56072a`, instrumentation packaging fix `475cbd6`; done.
- T4 — [S1–S6] One consolidated Android acceptance run after T3; blocked on a test device and an isolated backend.
- T5 — [S7] In-app copyable, scrubbed Excel download diagnostics; bounded worker; `1a0d221`; done.

## Log

L1 — "ok dale" accepted the immediately preceding proposal:

> 1. Recuperar o rehacer la pantalla de inicio de sesión y descarga.
> 2. Guardar los viajes cuando no hay internet o vence la sesión, para sincronizarlos después sin que se pierdan.
> 3. Probar en Android que cada conductor pueda descargar y abrir un Excel con solo sus propios viajes.

L2 — Prior recorded decisions (Engram #1067–1068): email/password; history private to the account, never reassign legacy ownerless rows; no fallback to the public history from the new capture/export path. Captures with a known signed-in owner remain attributable while offline or expired; a deliberate sign-out ends that ownership for new captures. A different account never sees or uploads the previous owner's queued histories. Export uses the existing workbook column contract.

L3 — Recovery: saved DB/storage `5284df0`, XLSX writer `b55ee32`, authenticated transport `f9294a7`; no matching recoverable preexisting UI found in the Git object scan. Offline JVM baseline at `f9294a7`: 321 passed, 0 failures/errors/skipped. ADB currently lists no device or emulator. Main HUD worktree untouched.

L4 — Queue: independent verifier reproduced padded-ID corruption; fixed with RED/GREEN (1/13 failed before fix, 334 JVM suite passed after). Native approval acknowledged and authority consumed (`review-620010bb9ffa98c3`); `0f4dd05` cherry-picked as `797de8b` with identical queue files. Offline Android lint unavailable (lint-gradle 31.2.2 not cached).

L5 — Export: independent verifier reproduced null numbers becoming zero; nullable numeric/boolean read DTOs preserve missing values without changing auth/write DTOs. RED 1/11; GREEN 36 focused and 332 JVM; independent focused 36, independent scratch probes 2/2 green and 2/2 red when reverting nullability. Native approval acknowledged and authority consumed (`review-9392153a5564aec1`); export in `6f8fc18`. Combined suite: 345 tests, no failures/errors/skips. Each behavior slice includes its tests and exceeds the ~400-line target. No delivery authorized. T3 must use a private temporary file and expose it only after successful export.

L6 — Session controller: independent verification identified and confirmed a fix for the unexpired-token sign-out race. Native review `review-7c2c49287a1b6481` required durable logout invalidation and ordered interactive auth attempts. The 158-line correction passed 361 JVM tests (writer) and 16 focused plus 8 verifier probes independently, but native review escalated (`targeted_validator_rejected`, `native_stop_required`). No approval or reset. User later asked "ya el que fallo es gwbtle ai y puedes omitir esa pru3ba ?" and explicitly chose to disable RDD only for this clone and continue with tests. Effective clone-local off, global on. Android storage must implement the durable invalidation contract and reject sessions for a different configured endpoint. No publishing authorized.

L7 — "mejor construye todo y probamos depues todo una sola". Keep automated checks during implementation and group the human/device validation into a single end-to-end pass on the completed test APK.

L8 — Private sync `2c6473e`: 8 focused tests and 369 JVM suite passed for the writer; independent 8 focused and 8 supplemental probes passed, including expired offline retention, account switch, failed writes, cancellation and overlap. An initial shared build failed while the Android store files were still being written; isolated verification and the subsequent shared snapshot passed. The slice exceeds the ~400-line target principally because of its accompanying behavior tests. App integration and device acceptance remain pending.

L9 — Android session store `51a66a9`: 13 focused and 382 full JVM green (writer); 13 focused and 10 independent probes green; one independent probe expectation corrected to account for preserved trailing slash. Five Android Keystore tests compile but await device execution in T4. Process restart invalidation proven at the storage seam; abrupt power-loss durability not verified. Slice exceeds ~400 lines including its JVM and instrumented tests.

L10 — Android capture runtime `1eaad3d`: one owner-bound destination for captured private trips, no legacy fallback on failure; guest/legacy branches retained. 413 JVM tests passed; independent 31 focused and 426 scratch total (including 13 probes); Android tests compile, no device run. The isolated wiring slice exceeds ~400 lines with its integration and behavioral tests. Device acceptance must exercise reconnect and switching accounts in-trip; unbound trips and OCR misses follow the legacy path and do not appear in the private export.

L11 — T3 in-app download `d56072a`: 438 JVM passed; independent 36 focused and 449 total (including 11 scratch probes) passed, Android tests compiled. DEX initially rejected spaces in instrumentation method names; `475cbd6` fixes naming only. Gradle packaged both APKs successfully after correction; `aapt badging` exited 1 on a framework icon, but direct binary manifest inspection, signatures and ZIP integrity succeeded. App APK 1.0.198 code 199: `/tmp/danub-xlsx-apk.8SGC5N/app/build/outputs/apk/debug/app-debug.apk`; source checksums match committed app tree. No release or install.

L12 — T4 prerequisites: no ADB device, emulator executable unavailable at configured SDK, Docker daemon permission denied and no local `psql`/Supabase CLI. Do not install over an existing app without authorizing the specific target and checking signatures, deploy to production, or use real driver data for acceptance. Once a suitable Android target and isolated backend are available, run Keystore instrumentation, two-account sign-in/isolation, offline offer+trip capture and reconnect drain, and the actual Android picker/open-XLSX flow in one session.

L13 — User observed working sign-in and a failed Excel export in the test APK. No USB access: "pero agrega cosola a la app para yo p9der copiar y pegat porwue nonpuedo conevtar un telefono por usb esroybusando tailscale". Diagnose the Excel failure without logging credentials, private account or trip data. No new publication or production mutation in this request.

L14 — T5 diagnostic `1a0d221`: writer reported 58 focused and 457 full JVM green; independent verification 70 focused, 469 full (including 12 probes) green, Android tests compiled. Four deliberate mutations each produced RED on independent probes. Allowlisted codes distinguish missing table/schema cache from permission denied; unknown wire codes and all private data are excluded; text is bounded and cleared per attempt and on sign-out. Not recorded for pre-export states (signed out, busy, changed owner): UI stays without diagnostic there. Advisories only. Published as test APK `v1.0.198-test.2`.

L15 — Real-device report: sign-in worked; Descargar Excel failed. Copyable diagnostic from build 199: stage "lectura del historial", operation "cabecera de driver_offers", server failure, HTTP 404, PostgREST PGRST205 (missing table or schema cache). The project had only 3 prior migrations, so the private tables had never been created. After explicit user authorization ("Aplicá la migración a mi Supabase ahora"), applied `supabase/migrations/20261204093000_driver_owned_history.sql` (sha256 facd8c7a…) to project lcvohyzphbatzzcokcsc. Verified both tables exist, RLS enabled, 2 policies each, authenticated SELECT+INSERT allowed, UPDATE denied, anon denied. Additive change only; legacy tables and rows untouched; zero backfill. No new APK required: pending user retest of Descargar Excel, then T4.
