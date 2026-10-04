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
Upload ONLY `danub-$TAG.apk` as a single, clean asset clearly showing the version:
```bash
cp dist/danub.apk "dist/danub-${TAG}.apk"

gh release create "$TAG" \
  "dist/danub-${TAG}.apk" \
  --title "Danub $TAG (Build $VERSION_CODE) - <Summary>" \
  --notes "<Changelog bullet points in Spanish>"

rm "dist/danub-${TAG}.apk"
```

### 6. Deliver Direct Links
Always provide:
- Latest release page: `https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest`
- Direct APK download URL: `https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/$TAG/danub-$TAG.apk`
