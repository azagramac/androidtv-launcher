# Building Locally & CI/CD

## Prerequisites

- **JDK 21** (Temurin recommended; `sourceCompatibility` / `targetCompatibility` is Java 17)
- **Android SDK** with `platforms;android-37.1` and `build-tools;37.0.0` (`ANDROID_HOME` or `local.properties` with `sdk.dir=...`)

## Gradle Commands

```bash
# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Run Android Lint (release)
./gradlew :app:lintRelease

# Build release APK
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/AndroidTvLauncher-release.apk
```

## Signing Configuration

- **Local debug sideload (default):** If `keystore.properties` is not present in the repository root, `assembleRelease` signs with the Android debug key.
- **Release keystore:** Create `keystore.properties` in the repository root (already listed in `.gitignore`):
  ```properties
  storeFile=release.jks
  storePassword=<store-password>
  keyAlias=<key-alias>
  keyPassword=<key-password>
  ```
- **Strict CI enforcement:** Passing `-PrequireReleaseSigning=true` fails the build if `keystore.properties` is missing, preventing accidental debug-signed releases.

## GitHub Actions Release Pipeline

The workflow [`.github/workflows/release.yml`](../.github/workflows/release.yml) runs on `v*` tag pushes or manual `workflow_dispatch`:

1. Sets up JDK 21, Gradle cache, and Android SDK `37.1`.
2. Decodes the release keystore from GitHub Secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`, optional `KEY_ALIAS`).
3. Runs `:app:testDebugUnitTest` and `:app:lintRelease` (uploads Lint reports artifact and writes a summary table).
4. Builds the signed release APK (`-PappVersionName=... -PrequireReleaseSigning=true`), verifies the signature with `apksigner`, inspects badging with `aapt2`, and generates a `.sha256` checksum.
5. Publishes a GitHub Release (`master` / clean tags → Latest Stable; `develop` / `-*` tags → Pre-release) and optionally sends the APK to Telegram (`TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`).
