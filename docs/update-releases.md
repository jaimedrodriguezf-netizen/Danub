# Publishing Danub In-App Update Releases

Generate `update.json` offline after building and verifying the APK, then upload the APK to its versioned GitHub Release and upload/replace `update.json` on the rolling `update-latest` release channel. No hosted backend is required; the app polls `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/update-latest/update.json` and treats HTTP `404` cleanly as no update available. The `update-latest` release must stay a prerelease so `/releases/latest` keeps pointing to the newest stable release.

## Quick path

1. Build and test the release APK so `version.properties` reflects the final post-build version:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
2. Write plain-text UTF-8 release notes (literal text; no HTML interpretation) to a temporary file, e.g. `/tmp/release-notes.txt`.
3. Generate `update.json` using post-build `version.properties`, the built APK, the release tag and the uploaded APK asset name:
   ```bash
   python3 scripts/create_update_manifest.py \
     --apk dist/danub.apk \
     --version-properties version.properties \
     --notes-file /tmp/release-notes.txt \
     --tag v1.0.207-test.1 \
     --asset-name danub-v1.0.207-test.1.apk \
     --output /tmp/update.json
   ```
   For stable releases the defaults (`v<MAJOR>.<MINOR>.<PATCH>` and `danub-<tag>.apk`) apply.
4. Upload the APK to its release (`gh release create ... --prerelease` for test builds, no `--prerelease` for stable), then publish the metadata channel once and refresh it on every release:
   ```bash
   gh release view update-latest --repo jaimedrodriguezf-netizen/Danub >/dev/null 2>&1 \
     || gh release create update-latest --repo jaimedrodriguezf-netizen/Danub --prerelease \
          --title "Danub update-latest (canal de actualizaciones)" --notes "Metadatos de actualización en vivo."
   gh release upload update-latest /tmp/update.json --repo jaimedrodriguezf-netizen/Danub --clobber
   ```
   During bootstrap of older installs that still read `/releases/latest/download/update.json`, also upload the same `update.json` to the current latest stable release.

## Contract & tool scope

| Item | Behavior |
|---|---|
| Asset URL | `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/<tag>/<asset>.apk` |
| Metadata URL | `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/update-latest/update.json` (HTTP `404` handled cleanly) |
| Version fields | Reads post-build `MAJOR`, `MINOR`, `PATCH` (`versionName` without `v`) and positive `VERSION_CODE` (`<= 2^63 - 1`) |
| Size & notes caps | APK `1..150 MiB`; deterministic UTF-8 JSON `<= 64 KiB`; rejects unsafe ASCII control characters |
| Output safety | Writes atomically on success only; refuses to overwrite an existing `--output` file |
| Verification boundary | Offline CLI only hashes bytes and reads `version.properties`; it does **not** parse `AndroidManifest.xml`, inspect ZIP entries, or verify APK signatures |

## Pre-publish release checklist

- [ ] **Post-build metadata**: `update.json` was generated *after* `assembleDebug` incremented `version.properties`.
- [ ] **APK version match**: Built APK `versionCode` and `versionName` match `version.properties` and `update.json` (Android's installer and in-app policy reject mismatches).
- [ ] **Signing identity preserved**: APK is signed with the current Danub signing key (replacing the key breaks in-place updates; Android's installer rejects key mismatches).
- [ ] **Release asset**: GitHub Release `<tag>` contains the uploaded APK (`danub-<tag>.apk`).
- [ ] **Metadata channel updated**: `update.json` for this version was uploaded with `--clobber` to the `update-latest` prerelease; old bootstrap installs also see it through the latest stable release asset when needed.
- [ ] **First-time bootstrap**: Devices without an updater-enabled Danub build must install the bootstrap APK manually once before in-app updates apply.

## Verify offline script tests

```bash
python3 -m unittest discover -s scripts/tests -v
```
