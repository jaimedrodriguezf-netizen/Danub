# Danub In-App Updates (T2 Policy & Manifest Contract)

## Sources & URL Trust
- Metadata URL constant: `UpdateUrlPolicy.METADATA_URL` (`https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/update-latest/update.json`). The rolling `update-latest` prerelease tag only hosts `update.json`, so both stable and test builds discover the newest published version without changing `/releases/latest`; the release process updates that asset on every publish (HTTP `404` is handled as unavailable until the channel exists).
- `UpdateUrlPolicy.validateApkUrl(rawUrl)` / `validateMetadataUrl(rawUrl)` return `UrlValidationResult.Valid(normalizedUrl)` or `UrlValidationResult.Invalid(reason)`.
- APK initial URLs must be `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/<tag>/<apkasset>.apk` with no credentials, explicit/non-default ports, queries, fragments, backslashes, or dot/encoded traversal segments.
- **T3 redirect obligation**: Initial URL validation does NOT validate HTTP redirects. The T3 HTTP fetcher (`UpdateRedirectPolicy` + `UpdateDownloader`) separately enforces HTTPS-only redirects (`followRedirects=false`, `followSslRedirects=false`, max 5 hops, loop detection, pre-request hop validation) allowing `github.com` exact Danub release routes (metadata `latest` -> `download/<tag>/update.json`; APK pinned release route) and `release-assets.githubusercontent.com` (signed query permitted on CDN only). CDN hostname alone does NOT authenticate file contents; exact size + SHA-256 and T3b package/version/signer checks are mandatory.

## T3 Downloader Contract (`UpdateDownloader` & `UpdateRedirectPolicy`)
- `suspend fun fetchManifest(currentVersionCode: Long): UpdateFetchResult` (runs on `Dispatchers.IO`, no auth headers, streams <= 64 KiB even when `Content-Length` is unknown, parses via `UpdateManifest.fromJson`):
  - Returns `UpdateFetchResult.UpdateAvailable(manifest)`, `NoUpdate(current, remote)`, `Unavailable(reason)` on HTTP 404 (explicit no-release state), or `Invalid(reason)`. Throws `IOException` on transport/redirect/HTTP/overflow errors, `CancellationException` on job cancel.
- `suspend fun download(manifest: UpdateManifest, updateDirectory: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File`:
  - Revalidates all `UpdateManifest` fields before any network or file write (`IllegalArgumentException` on unsafe manifest).
  - Streams to a unique `.part` file, aborts before writing beyond `manifest.sizeBytes` (`<= 150 MiB`), verifies exact byte count and SHA-256, and atomically moves to a distinct verified `.apk` file. Only its own `.part` file is deleted on failure/cancel.
  - Cancel via coroutine `Job.cancel()`, which immediately cancels OkHttp calls and closes active streams. Does NOT install or execute APKs (T3b). Fake OkHttp `Interceptor` unit checks do not prove live network socket or TLS handshake behavior.

## Manifest Contract (`UpdateManifest`)
- Fields: `versionCode: Long`, `versionName: String`, `apkUrl: String`, `sha256: String` (normalized lowercase 64-hex), `sizeBytes: Long` (`1..150 MiB`), `releaseNotes: String` (arbitrary literal string within `MAX_METADATA_BYTES` without unsafe ASCII control characters; `<`/`>` prose and markup-looking text are preserved literally).
- Entry point: `UpdateManifest.fromJson(json: String, currentVersionCode: Long): UpdateManifestResult`:
  - `UpdateManifestResult.UpdateAvailable(manifest)` when valid and `manifest.versionCode > currentVersionCode`.
  - `UpdateManifestResult.NoUpdate(currentVersionCode, remoteVersionCode)` when valid and `remoteVersionCode <= currentVersionCode`.
  - `UpdateManifestResult.Invalid(reason)` for malformed or duplicate-key JSON, decimal/string numeric coercion, missing/invalid fields, unsafe control chars, or policy violations.
- **T3/T4 fetcher, UI & installer obligations**:
  - Bound metadata download size to `UpdateManifest.MAX_METADATA_BYTES` (64 KiB) before buffering in memory.
  - Bound APK download to `manifest.sizeBytes` (`<= 150 MiB`) and verify exact byte count + SHA-256 digest before installer handoff.
  - Render `releaseNotes` strictly as literal plain text (e.g., `TextView.setText(...)` with NO `Html.fromHtml`, NO `WebView`, and NO `autoLink`/clickable linkification); never auto-install silently or enforce mandatory updates (user chooses Update vs Later).
  - Verify downloaded APK signing certificate and `packageName`/`versionCode` against the installed app and `manifest` via Android package/signing APIs before invoking the system installer.

## T3b Verification & Install Bridge (`UpdateApkPolicy` & `UpdateInstaller`)
- `AndroidManifest.xml` declares `REQUEST_INSTALL_PACKAGES` and a non-exported `FileProvider` (`${applicationId}.updates`, `grantUriPermissions="true"`) scoped strictly by `res/xml/update_file_paths.xml` to `<cache-path name="updates" path="updates/" />`.
- `UpdateApkPolicy` enforces fail-closed pure checks: positive/trusted `UpdateManifest` bounds, regular `.apk` file strictly inside `cacheDir/updates` canonical path (no symlinks/escapes), exact byte length and SHA-256 re-verification, `packageName` match, strictly newer `versionCode`, `versionName` match, and exact current signer SHA-256 **set** equality (derived at runtime from `PackageManager`; API 28+ `GET_SIGNING_CERTIFICATES` uses `signingCertificateHistory.last()` for single-signer or all `apkContentsSigners` when `hasMultipleSigners()` without accepting rotated/historical keys; API 26-27 uses `GET_SIGNATURES`).
- `UpdateInstaller.prepareInstall(context, apkFile, manifest)` runs off-main (`Dispatchers.IO`, propagating `CancellationException`) and returns `UpdateInstallResult`:
  - `ReadyToInstall(installIntent)`: `ACTION_VIEW` with `content://` `FileProvider` URI, `application/vnd.android.package-archive`, and `FLAG_GRANT_READ_URI_PERMISSION` (never `file://`). Caller launches explicitly on user action; Android's system installer performs final APK signature/integrity verification.
  - `PermissionRequired(settingsIntent)`: `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for `package:${context.packageName}` when `canRequestPackageInstalls()` is false.
  - `Rejected(reason)`: fail-closed validation/IO/package error.
- **T4 UI & Cache Ownership Contract**:
  - Download APKs into `UpdateInstaller.updatesDirectory(context)` (`cacheDir/updates`).
  - Never auto-start `installIntent` silently; after returning from `PermissionRequired(settingsIntent)`, T4 UI MUST re-call `prepareInstall(...)` to revalidate before launching the installer.
  - `UpdateInstaller` never deletes APKs; T4 UI owns deleting cached APK files only after the user install flow completes, is canceled, or is superseded.

## T4 UI Integration & Installer Handoff (`UpdateUiState` & `UpdateUiController`)
- `MainActivity` exposes an explicit `Buscar actualizaciones` button near `tvAppVersion` in `headerMain`; the manual button shows every check state, while `onResume` runs a silent automatic check (`UpdateUiController.startAutomaticCheck()`) that shows only the existing `UpdateAvailable` in-app dialog when a newer `versionCode` exists and stays silent for `NoUpdate`/`Unavailable`/`Invalid`/network errors (no forced update). `releaseNotes` is rendered via literal `TextView.setText(...)` with `autoLinkMask = 0`, `linksClickable = false`, and no `Html`/`WebView`.
- `UpdateUiController` serializes checks/downloads (disabling double-taps), cancels active coroutine jobs/dialogs on user `Cancelar`/`Más tarde` or `MainActivity.onDestroy()`, restores the button on all terminal/cancelled states, and catches `ActivityNotFoundException`/`SecurityException` on settings/installer launches.
- Session memory only holds `(manifest, apkFile)` during an active user-initiated flow: returning from `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` via `ActivityResultContracts.StartActivityForResult` revalidates through `UpdateInstaller.prepareInstall(...)`, offers `Reintentar`/`Cancelar` without looping if still denied, requires explicit `Instalar` confirmation on `ReadyToInstall`, keeps the APK available during handoff, and reports `"Instalador del sistema abierto..."` without claiming installation completed.
- **Verification limit**: JVM unit tests verify pure `UpdateUiController`/`UpdateUiState` state transitions, cancellation, concurrency guards, and permission-return revalidation using a fake `UpdateGateway`; live Android `AlertDialog`, `ActivityResultLauncher`, `PackageManager`, and system installer handoff remain unverified without an Android device/emulator.
