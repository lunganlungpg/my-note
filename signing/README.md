# Signing and releasing

Android installs an update only when it is signed with the same key as the app on the phone. Up to version 7 every release was signed with a new, throw-away key, so each update meant uninstalling the app and losing its notes. From version 8 on there is one permanent key.

**The key is not in this repository.** The owner keeps two things, in a password manager for example: the key file `livemaths-release.p12` and its password. Without them no update can be made for the installed app.

[`certificate.sha256`](certificate.sha256) is the fingerprint of the key's public certificate. The release workflow refuses an APK signed with any other key.

## Once: let GitHub sign for you

In this repository open **Settings → Secrets and variables → Actions → New repository secret** and add:

| Name | Secret |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | the key file as text (`base64 -w0 livemaths-release.p12`) |
| `RELEASE_STORE_PASSWORD` | the password |

## Every release

1. Raise `versionName` and `versionCode` in `app/build.gradle.kts` (8.0.1 is `80001`) and describe the changes in `CHANGELOG.md`.
2. Wait for the green tick on [CI](../../../actions/workflows/ci.yml).
3. Publish a [new release](../../../releases/new) with the tag `v8.0.1`.

The [release workflow](../.github/workflows/release.yml) tests the code, builds and signs the APK and adds it to the release a few minutes later.

## Signing by hand

Without the secrets, sign the APK on your computer and push it to a branch named `signed-apk/<tag>`; the workflow checks it and attaches that one.

```bash
apksigner sign --ks livemaths-release.p12 --ks-key-alias upload --out LiveMathsNote-8.0.1.apk app-release.apk
```

## Registering with Google

From 2027 on, Google extends its [developer verification](https://developer.android.com/developer-verification) to every country and to apps that don't come from a store. An app whose developer isn't registered can then only be installed with extra steps.

For students and hobbyists there is a free *limited distribution* account. It needs no identity document and covers up to 50 phones; for more there is a full account. Registering this app takes its ID, `io.github.lunganlungpg.livemaths`, and the fingerprint in `certificate.sha256`.
