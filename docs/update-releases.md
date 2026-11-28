# Publishing Danub In-App Update Releases

Generate `update.json` offline after building and verifying the APK, then upload both `danub-<tag>.apk` and `update.json` to the same GitHub Release. No hosted backend is required; the app polls GitHub's `latest` release route and treats HTTP `404` cleanly as no update available.

## Quick path

1. Build and test the release APK so `version.properties` reflects the final post-build version:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
2. Write plain-text UTF-8 release notes (literal text; no HTML interpretation) to a temporary file, e.g. `/tmp/release-notes.txt`.
3. Generate `update.json` using post-build `version.properties` and the built APK:
   ```bash
   python3 scripts/create_update_manifest.py \
     --apk dist/danub.apk \
     --version-properties version.properties \
     --notes-file /tmp/release-notes.txt \
     --output /tmp/update.json
   ```
4. Upload **both** `danub-v<MAJOR>.<MINOR>.<PATCH>.apk` and `update.json` to the GitHub Release tagged `v<MAJOR>.<MINOR>.<PATCH>`.

## Contract & tool scope

| Item | Behavior |
|---|---|
| Asset URL | `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v<MAJOR>.<MINOR>.<PATCH>/danub-v<MAJOR>.<MINOR>.<PATCH>.apk` |
| Metadata URL | `https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest/download/update.json` (HTTP `404` handled cleanly) |
| Version fields | Reads post-build `MAJOR`, `MINOR`, `PATCH` (`versionName` without `v`) and positive `VERSION_CODE` (`<= 2^63 - 1`) |
| Size & notes caps | APK `1..150 MiB`; deterministic UTF-8 JSON `<= 64 KiB`; rejects unsafe ASCII control characters |
| Output safety | Writes atomically on success only; refuses to overwrite an existing `--output` file |
| Verification boundary | Offline CLI only hashes bytes and reads `version.properties`; it does **not** parse `AndroidManifest.xml`, inspect ZIP entries, or verify APK signatures |

## Pre-publish release checklist

- [ ] **Post-build metadata**: `update.json` was generated *after* `assembleDebug` incremented `version.properties`.
- [ ] **APK version match**: Built APK `versionCode` and `versionName` match `version.properties` and `update.json` (Android's installer and in-app policy reject mismatches).
- [ ] **Signing identity preserved**: APK is signed with the current Danub signing key (replacing the key breaks in-place updates; Android's installer rejects key mismatches).
- [ ] **Dual release assets**: GitHub Release `v<MAJOR>.<MINOR>.<PATCH>` contains both `danub-v<MAJOR>.<MINOR>.<PATCH>.apk` and `update.json`.
- [ ] **First-time bootstrap**: Devices without an updater-enabled Danub build must install the bootstrap APK manually once before in-app updates apply.

## Verify offline script tests

```bash
python3 -m unittest discover -s scripts/tests -v
```
