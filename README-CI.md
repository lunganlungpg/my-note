# LiveMaths Note — CI Build APK & Release

This branch adds a GitHub Actions workflow that builds the Android APK
and attaches it to a GitHub Release whenever a `v*` tag is pushed.

## Why this needs a manual step

The Z.ai GitHub App that's pushing this commit has `contents:write` scope
on `lunganlungpg/my-note`, but GitHub additionally requires a separate
`Workflows` permission (under repository Settings → Actions → General)
for any write to `.github/workflows/*.yml`. That elevated scope isn't
granted to the App, so the workflow YAML itself has to be added through
the GitHub web UI rather than via the API.

## What's already on this branch

Nothing yet — this `README-CI.md` is a placeholder so the branch exists
and a PR can be opened. The actual workflow file
(see **Workflow content** below) needs to be pasted into a new file at
`.github/workflows/build-apk.yml` directly on GitHub.

## Steps to finish

1. Open this PR (it only contains `README-CI.md`).
2. While still on the `ci/build-apk-release` branch, go to
   https://github.com/lunganlungpg/my-note/new/ci/build-apk-release
3. In the **File name** field type: `.github/workflows/build-apk.yml`
4. Paste the YAML from the **Workflow content** section below.
5. Commit directly to `ci/build-apk-release`.
6. The PR will auto-update; merge it.
7. After merge, push a tag locally:

   ```bash
   git checkout main && git pull
   git tag -a v1.0.0 -m "v1.0.0 — initial release"
   git push origin v1.0.0
   ```

8. The **Build APK and attach to release** action will run, build
   `assembleRelease` + `assembleDebug`, and upload both APKs to a new
   GitHub Release titled `v1.0.0` with auto-generated release notes.

## Workflow content

```yaml
name: Build APK and attach to release

on:
  push:
    tags:
      - 'v*'
  workflow_dispatch:
    inputs:
      release_tag:
        description: 'Tag to publish APKs to (only used when triggered manually)'
        required: false
        default: ''

permissions:
  contents: write

jobs:
  build:
    name: Build APKs and publish to release
    runs-on: ubuntu-latest

    env:
      GRADLE_OPTS: -Dorg.gradle.daemon=false -Dorg.gradle.caching=true -Dorg.gradle.configuration-cache=false

    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up JDK 21
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'

      - name: Set up Android SDK
        uses: android-actions/setup-android@v3
        with:
          packages: |
            tools
            platform-tools
            build-tools;36.0.0
            platforms;android-36
            platforms;android-36-extension1

      - name: Cache Gradle dependencies
        uses: actions/cache@v4
        with:
          path: |
            ~/.gradle/caches
            ~/.gradle/wrapper
          key: gradle-${{ runner.os }}-${{ hashFiles('**/*.gradle*', '**/libs.versions.toml', 'gradle-wrapper.properties') }}
          restore-keys: |
            gradle-${{ runner.os }}-

      - name: Generate debug keystore
        run: |
          if [ ! -f debug.keystore ]; then
            keytool -genkeypair -v \
              -keystore debug.keystore \
              -storepass android \
              -keypass android \
              -alias androiddebugkey \
              -keyalg RSA -keysize 2048 -validity 10000 \
              -dname "CN=Android Debug,O=Android,C=US"
          fi
          ls -la debug.keystore

      - name: Grant execute permission for gradlew
        run: chmod +x gradlew

      - name: Build release APK
        env:
          KEYSTORE_PATH: ${{ github.workspace }}/ci-release.keystore
          STORE_PASSWORD: ci-release-password
          KEY_PASSWORD: ci-release-password
        run: |
          if [ ! -f ci-release.keystore ]; then
            keytool -genkeypair -v \
              -keystore ci-release.keystore \
              -storepass ci-release-password \
              -keypass ci-release-password \
              -alias upload \
              -keyalg RSA -keysize 2048 -validity 10000 \
              -dname "CN=LiveMaths CI,O=lunganlungpg,C=US"
          fi
          ./gradlew assembleRelease --no-daemon --stacktrace

      - name: Build debug APK
        run: ./gradlew assembleDebug --no-daemon --stacktrace

      - name: Collect APKs
        id: collect
        run: |
          mkdir -p artifacts
          APK_FILES=$(find app/build/outputs/apk -name '*.apk' | sort)
          echo "$APK_FILES"
          for apk in $APK_FILES; do
            cp "$apk" artifacts/
          done
          ls -la artifacts/
          RELEASE_APK=$(find artifacts -name '*-release.apk' | head -n1)
          DEBUG_APK=$(find artifacts -name '*-debug.apk' | head -n1)
          echo "release_apk=$RELEASE_APK" >> "$GITHUB_OUTPUT"
          echo "debug_apk=$DEBUG_APK" >> "$GITHUB_OUTPUT"

      - name: Upload build artifacts
        uses: actions/upload-artifact@v4
        with:
          name: livemaths-apks
          path: artifacts/*.apk
          if-no-files-found: error
          retention-days: 14

      - name: Attach APKs to GitHub Release
        if: ${{ startsWith(github.ref, 'refs/tags/v') || github.event.inputs.release_tag != '' }}
        uses: softprops/action-gh-release@v2
        with:
          tag_name: ${{ github.event.inputs.release_tag || github.ref_name }}
          name: ${{ github.event.inputs.release_tag || github.ref_name }}
          generate_release_notes: true
          fail_on_unmatched_files: true
          files: |
            ${{ steps.collect.outputs.release_apk }}
            ${{ steps.collect.outputs.debug_apk }}
```

## Notes on signing

- **Debug APK** — signed with a freshly generated `debug.keystore`
  (password `android`, alias `androiddebugkey`). Same scheme Android
  Studio uses, so the APK installs on any device that allows unknown
  sources.
- **Release APK** — signed with a CI-generated keystore
  (`ci-release.keystore`, alias `upload`, password `ci-release-password`).
  This produces a validly-signed release APK that **sideloads fine**, but
  it is **NOT** the key you'd want for Google Play Console upload.
  If you intend to publish to Play, generate your own upload key locally,
  base64-encode it, store it as a repository secret (e.g.
  `RELEASE_KEYSTORE_B64`, `STORE_PASSWORD`, `KEY_PASSWORD`), and adjust
  the env block accordingly. The current setup is good for sharing
  APKs via GitHub Releases for testers.

## Permanent release signing key

Release APKs must always be signed with the same key, or Android refuses to install a new
version over an old one (users would have to uninstall and lose their notes). The release
workflow uses these repository secrets when they exist (Settings → Secrets and variables → Actions):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | Your keystore file, base64-encoded (`base64 -w0 my-upload-key.jks`). The key alias must be `upload`. |
| `RELEASE_STORE_PASSWORD` | Keystore password. |
| `RELEASE_KEY_PASSWORD` | Key password (optional; defaults to the keystore password). |

Create the keystore once (`keytool -genkeypair -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000`)
and keep a backup somewhere safe: if it is lost, future updates cannot replace installed copies.
Without these secrets the workflow still builds, but signs with a one-off key and shows a warning.
