# Kairo 2.9.3 — complete bundle (PRIVATE: contains the release signing key)

| Path | What it is |
|---|---|
| `source/` | Full Android source (Kotlin/Jetpack Compose, Gradle KTS). Commit 00422ee. |
| `apk/Kairo-2.9.3.apk` | Prebuilt signed release APK (versionCode 24, versionName 2.9.3). |
| `signing/lumi-release.jks` | Release keystore (alias `lumi`). Same key as all previous Kairo versions — reuse it so updates install over old installs. Never generate a new key. |
| `signing/keystore.properties` | storePassword, keyPassword, keyAlias, storeFile for the keystore above. |
| `build.sh` | One-command build: copies signing config into the source and runs `./gradlew assembleRelease`. |
| `MANIFEST.json` | Machine-readable version of this table. |

## Package facts
- applicationId: `com.mazharansari.lumi` (app name Kairo) — do not change, or updates won't install over existing installs.
- Signer cert SHA-256: `3b38bb19690b1506e237b120c24871ea8d727aff841ea24538101fb4a0d9c15c`
- compileSdk 36, JDK 17, Android Gradle Plugin via Gradle wrapper.

## Build and sign (for an AI agent or a human)
Requirements: JDK 17, Android SDK (platform 36 + build-tools), `ANDROID_HOME` set.
```
bash build.sh
```
Output: `source/app/build/outputs/apk/release/*.apk`, signed with the keystore in `signing/`.
Verify: `apksigner verify --print-certs <apk>` must show the SHA-256 above.

For each new version: bump `versionCode` and `versionName` in `source/app/build.gradle.kts`.

## Security
This bundle contains the signing key and its passwords. Anyone with it can publish updates as Kairo. Do not commit `signing/` to a public repo or share this link publicly.

Note: source/app/libs/sherpa-onnx-2.0.4.aar (41MB) GitHub API blob limit ki wajah se repo mein nahi hai — local bundle ~/workspace/kairo-app/source/app/libs/ mein mehfooz hai, build se pehle wapas rakho.
