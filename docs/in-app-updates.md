# Danub In-App Updates (T2 Policy & Manifest Contract)

## Sources & URL Trust
- Planned metadata URL constant: `UpdateUrlPolicy.METADATA_URL` (`https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest/download/update.json`).
- `UpdateUrlPolicy.validateApkUrl(rawUrl)` / `validateMetadataUrl(rawUrl)` return `UrlValidationResult.Valid(normalizedUrl)` or `UrlValidationResult.Invalid(reason)`.
- APK initial URLs must be `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/<tag>/<apkasset>.apk` with no credentials, explicit/non-default ports, queries, fragments, backslashes, or dot/encoded traversal segments.
- **T3 redirect obligation**: Initial URL validation does NOT validate HTTP redirects. The T3 HTTP fetcher must separately enforce HTTPS-only redirects (and pin/allowlist GitHub release CDN redirect targets).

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
