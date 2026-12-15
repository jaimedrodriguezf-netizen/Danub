---
name: github-apk-release
description: "Trigger: release, publish apk, publicar apk, subir apk, descargar desde github, github release, nueva version, empaquetar apk. Standard procedure to build, tag, commit, and publish APK releases directly to GitHub Releases in Danub."
license: Apache-2.0
metadata:
  author: gentleman-programming
  version: "1.0"
---

# GitHub APK Release Runbook (Danub)

This skill defines the standardized procedure for packaging, tagging, committing, and publishing APK releases directly to GitHub Releases so drivers can always download the latest APK from GitHub.

## Workflow

### 1. Run Tests & Build APK
```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH

./gradlew testDebugUnitTest
./gradlew assembleDebug
```
`assembleDebug` automatically increments `PATCH` and `VERSION_CODE` in `version.properties` and triggers `copyToDist` to update `dist/danub.apk` and `dist/index.html`.

### 2. Extract Version Metadata
Read `version.properties`:
```bash
MAJOR=$(grep '^MAJOR=' version.properties | cut -d= -f2)
MINOR=$(grep '^MINOR=' version.properties | cut -d= -f2)
PATCH=$(grep '^PATCH=' version.properties | cut -d= -f2)
VERSION_CODE=$(grep '^VERSION_CODE=' version.properties | cut -d= -f2)
TAG="v${MAJOR}.${MINOR}.${PATCH}"
```

### 3. Stage & Commit
```bash
git add app/ dist/ version.properties odd/ .agents/skills/
git commit -m "feat(release): update Danub ($TAG)"
```

### 4. Create and Push Git Tag
```bash
git tag -a "$TAG" -m "Release $TAG (Build $VERSION_CODE)"
git push origin main --tags
```

### 5. Publish to GitHub Releases
Upload ONLY `danub-$TAG.apk` as a single, clean asset clearly showing the version. Test builds use `--prerelease` (for example tag `v1.0.207-test.1`); stable releases omit it.
```bash
cp dist/danub.apk "dist/danub-${TAG}.apk"

gh release create "$TAG" \
  "dist/danub-${TAG}.apk" \
  --prerelease \
  --title "Danub $TAG (Build $VERSION_CODE) - <Summary>" \
  --notes "<Changelog bullet points in Spanish>"

rm "dist/danub-${TAG}.apk"
```

### 6. Publish update.json to the rolling metadata channel
Generate `update.json` for this exact tag/asset and update the prerelease `update-latest` asset so the "Buscar actualizaciones" button finds this version:
```bash
write_notes_file=/tmp/danub-release-notes.txt
printf '%s\n' "<Changelog bullet points in Spanish>" > "$write_notes_file"
python3 scripts/create_update_manifest.py \
  --apk dist/danub.apk \
  --version-properties version.properties \
  --notes-file "$write_notes_file" \
  --tag "$TAG" \
  --asset-name "danub-${TAG}.apk" \
  --output /tmp/update.json

gh release view update-latest --repo jaimedrodriguezf-netizen/Danub >/dev/null 2>&1 \
  || gh release create update-latest --repo jaimedrodriguezf-netizen/Danub --prerelease \
       --title "Danub update-latest (canal de actualizaciones)" --notes "Metadatos de actualización en vivo."
gh release upload update-latest /tmp/update.json --repo jaimedrodriguezf-netizen/Danub --clobber
```
For older bootstrap installs that still read `/releases/latest/download/update.json`, also upload the same `update.json` (or a manifest pointing to this release) to the current latest stable release. Do not mark `update-latest` as latest stable.

### 7. Deliver Direct Links
Always provide:
- Latest release page: `https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest`
- Direct APK download URL: `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/$TAG/danub-$TAG.apk`
