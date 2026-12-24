# Building Locally & CI/CD

## Prerequisites

- **JDK 21** (Temurin recommended; `sourceCompatibility` / `targetCompatibility` is Java 17)
- **Android SDK** with `platforms;android-37.1` and `build-tools;37.0.0` (`ANDROID_HOME` or `local.properties` with `sdk.dir=...`)

## Gradle Commands

```bash
# Run JVM unit tests (includes OtaUpdateTest, JellyfinOrderingTest & WallpaperProfileTest)
./gradlew :app:testDebugUnitTest

# Run Android Lint (release)
./gradlew :app:lintRelease

# Build release APK
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/AndroidTvLauncher-release.apk
```

## Optional TMDB API Key (Streaming Catalog Previews)

To embed a TMDB API key (v3 API Key or v4 Read Access Bearer Token) into `BuildConfig.TMDB_API_KEY`:

- **Local builds:** Add `TMDB_API_KEY=<your_key>` to `local.properties` (gitignored), or pass `-PtmdbApiKey=<your_key>` to Gradle.
- **GitHub Actions:** Configure the `TMDB_API_KEY` repository secret; `.github/workflows/release.yml` passes `-PtmdbApiKey="${TMDB_API_KEY}"` automatically.
- **Jellyfin:** No secret or key is needed — Jellyfin uses native Android TV `TvProvider` (`READ_TV_LISTINGS`).

## Signing Configuration

- **Local debug sideload (default):** If `keystore.properties` is not present in the repository root, `assembleRelease` falls back to the Android debug key.
- **Release keystore:** Create `keystore.properties` in the repository root (already listed in `.gitignore`):
  ```properties
  storeFile=release.jks
  storePassword=<store-password>
  keyAlias=<key-alias>
  keyPassword=<key-password>
  ```
- **Strict CI enforcement:** Passing `-PrequireReleaseSigning=true` fails the build if `keystore.properties` is missing, preventing accidental debug-signed releases.

## GitHub Actions Automatic 3-Channel Pipeline

The workflow [`.github/workflows/release.yml`](../.github/workflows/release.yml) runs automatically on pushes to `develop`, `main`/`master`, `v*` tags, or manual `workflow_dispatch` (no manual inputs required):

| Branch / Trigger | Tag & `VERSION_NAME` | APK Artifact | `versionCode` | Distribution |
| :--- | :--- | :--- | :--- | :--- |
| **`feature/*`, `hotfix/*`, `fix/*`** (`workflow_dispatch`) | `v<ver>-testing` | `androidtv-launcher-v<ver>-testing.apk` | `M*1000000 + m*10000 + p*100 + 1` | **Workflow Artifact + Summary only** *(no GitHub Release, 14-day retention)* |
| **`develop`** (push / merged PR) | `v<ver>-develop` | `androidtv-launcher-v<ver>-develop.apk` | `M*1000000 + m*10000 + p*100 + 1` | **Unified Pre-release** *(updated in-place per version)* |
| **`main` / `master`** (push / merged PR) | `v<ver>` | `androidtv-launcher-v<ver>-release.apk` | `M*1000000 + m*10000 + p*100 + 99` | **Latest (Stable) GitHub Release** |

### Pipeline Steps
1. Sets up JDK 21, Gradle cache, and Android SDK `37.1`.
2. Decodes the release keystore from GitHub Secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
3. Resolves the version, tag, channel, and monotonic `versionCode` (`-PappVersionName`, `-PappVersionCode`).
4. Runs `:app:testDebugUnitTest` and `:app:lintRelease` (uploads Lint reports artifact and writes a summary table).
5. Builds the signed release APK (`-PrequireReleaseSigning=true -PtmdbApiKey=...`), verifies the signature with `apksigner`, inspects badging with `aapt2`, confirms `assets/dexopt/baseline.prof` is packaged for ART `speed-profile`, and generates a `.sha256` checksum.
6. Publishes the GitHub Release (used directly by the launcher's built-in OTA updater) and optionally sends the APK to Telegram (`TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`).
