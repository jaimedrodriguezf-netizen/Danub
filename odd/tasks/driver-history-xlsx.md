# Driver history Excel export
Resumed from `f9294a7`; the previous uncommitted checkout and task file are unavailable. The source scope is the app; no publication or production database changes.

## Specs

- S1: "csv no fui claro es xlsx"
- S2: "haubquw haver uma exportscion de viajes oferta y viajes aceptado de con todos los dsros para ser analizsdod booters extras todo"
- S3: "y los tiempos yeso eso dsme mas detallado porfsvor todas las columnas"
- S4: "me refiero a la aplicacion el excel debe descaragr desde la app"
- S5: "ok dale" (authorization against the three pending items quoted at L1).

## Tasks

- T1 — [S1–S5] Durable capture and snapshot export foundations; queue `0f4dd05` on sibling feature branch, export commit pending; in progress.
- T2 — [S2,S5] Account session and owner-bound capture integration into Android; commit pending.
- T3 — [S1–S5] In-app account and XLSX download integration, verify in Android; commit pending.

## Log

L1 — "ok dale" accepted the immediately preceding proposal:

> 1. Recuperar o rehacer la pantalla de inicio de sesión y descarga.
> 2. Guardar los viajes cuando no hay internet o vence la sesión, para sincronizarlos después sin que se pierdan.
> 3. Probar en Android que cada conductor pueda descargar y abrir un Excel con solo sus propios viajes.

L2 — Prior recorded decisions (Engram #1067–1068): email/password; history private to the account, never reassign legacy ownerless rows; no fallback to the public history from the new capture/export path. Captures with a known signed-in owner remain attributable while offline or expired; a deliberate sign-out ends that ownership for new captures. A different account never sees or uploads the previous owner's queued histories. Export uses the existing workbook column contract.

L3 — Recovery: saved DB/storage `5284df0`, XLSX writer `b55ee32`, authenticated transport `f9294a7`; no matching recoverable preexisting UI found in the Git object scan. Offline JVM baseline at `f9294a7`: 321 passed, 0 failures/errors/skipped. ADB currently lists no device or emulator. Main HUD worktree untouched.
