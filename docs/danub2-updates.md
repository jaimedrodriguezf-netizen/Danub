# Danub 2 In-App Updates

Danub 2 includes its own in-app update flow (download + verified system installer handoff) so test builds update without manual APK transfers. It is intentionally isolated from Danub v1's channel.

## Channel & identity

| Item | Value |
|---|---|
| App package | `com.danub.v2` (parallel install with v1 `com.uberprofit.calculator`) |
| Metadata URL | `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/danub2-update-latest/update.json` |
| Rolling metadata release tag | `danub2-update-latest` (prerelease, hosts only `update.json`) |
| Per-build release tag | `danub2-v<versionName>` (e.g. `danub2-v2.0.1`) |
| Version file | `danub2/version.properties` (`MAJOR`, `MINOR`, `PATCH`, `VERSION_CODE`) |
| APK output | `danub2/build/outputs/apk/debug/danub2-debug.apk` |

Do NOT reuse v1's `update-latest` tag or v1 `version.properties`: v1 and Danub 2 have different package names, version codes and release assets.

## Behavior

- **Automatic check**: `MainActivity.onResume()` runs a silent check when idle. Only a newer version opens the in-app dialog; 404, network and parse errors stay silent.
- **Manual check**: the `Buscar actualizaciones` button on the home screen checks and reports every outcome (`UpToDate`, `Unavailable`, `Invalid`, `NetworkError`).
- **Flow**: `UpdateAvailable` (literal release notes, `Actualizar` / `Más tarde`) -> `Downloading` (progress, cancelable) -> `Verifying` -> `ReadyToInstall` (explicit `Instalar` opens the Android system installer) or `PermissionRequired` (`Abrir ajustes` opens `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`; returning revalidates via `UpdateInstaller.prepareInstall` and shows `Reintentar` / `Cancelar` if still denied).
- **Security checks before handoff** (ported from v1, unchanged): HTTPS-only GitHub/Danub initial URLs, strict redirect allow-list, bounded metadata (64 KiB) and APK (150 MiB) downloads, exact byte count + SHA-256, manifest `packageName` = `com.danub.v2`, downloaded `versionCode` > installed and matching manifest, `versionName` match, and exact current signer SHA-256 set equality. The Android system installer performs final APK verification.
- **Permissions**: `INTERNET`, `REQUEST_INSTALL_PACKAGES`, non-exported `FileProvider` authority `${applicationId}.updates` scoped to `cacheDir/updates` via `res/xml/update_file_paths.xml`.

## Publishing a Danub 2 build

1. Build and test (packaging increments `danub2/version.properties` on `:danub2` tasks only; v1 `version.properties` is untouched):
   ```bash
   ./gradlew :danub2:testDebugUnitTest :danub2:assembleDebug
   cat danub2/version.properties
   ```
2. Copy the built APK to a versioned file name and write plain-text UTF-8 release notes to `/tmp/danub2-notes.txt`.
3. Generate `update.json`:
   ```bash
   python3 scripts/create_update_manifest.py \
     --apk /tmp/danub2-v2.0.1.apk \
     --version-properties danub2/version.properties \
     --notes-file /tmp/danub2-notes.txt \
     --tag danub2-v2.0.1 \
     --asset-name danub2-v2.0.1.apk \
     --output /tmp/update.json
   ```
   The metadata file MUST be named `update.json` (GitHub uses the local filename as the asset name).
4. Publish the APK release and update the rolling metadata channel:
   ```bash
   gh release create danub2-v2.0.1 /tmp/danub2-v2.0.1.apk \
     --repo jaimedrodriguezf-netizen/Danub --prerelease \
     --title "Danub 2 v2.0.1 (Build <N>)" --notes-file /tmp/danub2-notes.txt

   gh release view danub2-update-latest --repo jaimedrodriguezf-netizen/Danub >/dev/null 2>&1 \
     || gh release create danub2-update-latest --repo jaimedrodriguezf-netizen/Danub --prerelease \
          --title "Danub 2 update-latest (canal de actualizaciones)" \
          --notes "Metadatos de actualización de Danub 2."
   gh release upload danub2-update-latest /tmp/update.json \
     --repo jaimedrodriguezf-netizen/Danub --clobber
   ```

Publishing requires explicit user authorization.

## Published baseline

- First release: [`danub2-v2.0.1`](https://github.com/jaimedrodriguezf-netizen/Danub/releases/tag/danub2-v2.0.1) (prerelease, Build 2, `com.danub.v2`, asset `danub2-v2.0.1.apk`, SHA-256 `b7bd327f185ba3fe522d3bc993200add069e2511bd3330ffcfaf05e4c4d10357`).
- Rolling channel `danub2-update-latest` is live with `update.json` pointing to that release.
- Test builds older than v2.0.1 (code 2) update in-app; an installed build at or above the remote `versionCode` reports `UpToDate`.

## Verification boundary

- JVM unit tests (`./gradlew :danub2:testDebugUnitTest`) cover manifest parsing, URL/redirect policies, downloader streaming/cancel/verification, APK policy, and UI state transitions with a fake gateway.
- Live Android dialogs, `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` handoff, FileProvider content URI and the system installer require device/emulator verification.
- Keep the APK signing key stable across Danub 2 builds; Android rejects in-place updates signed with a different key.
