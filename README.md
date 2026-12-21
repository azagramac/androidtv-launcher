<div align="center">
  <h1>📺 Android TV Launcher</h1>

  <p align="center">
    <a href="https://github.com/azagramac/androidtv-launcher/releases/latest">
      <img src="https://img.shields.io/github/v/release/azagramac/androidtv-launcher?sort=semver&style=for-the-badge&logo=github&label=Release&color=3B82F6" alt="Latest GitHub Release" />
    </a>
    <a href="https://github.com/azagramac/androidtv-launcher/actions/workflows/release.yml">
      <img src="https://img.shields.io/github/actions/workflow/status/azagramac/androidtv-launcher/release.yml?style=for-the-badge&logo=githubactions&logoColor=white&label=Release%20CI" alt="Release CI Status" />
    </a>
    <a href="https://github.com/azagramac/androidtv-launcher/releases">
      <img src="https://img.shields.io/github/downloads/azagramac/androidtv-launcher/total?style=for-the-badge&logo=android&logoColor=white&label=Downloads&color=2E7D32" alt="GitHub Downloads" />
    </a>
    <img src="https://img.shields.io/badge/Android%20TV-14%2B%20(API%2034%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android TV 14+ (API 34+)" />
    <img src="https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20armeabi--v7a-0091BD?style=for-the-badge&logo=arm&logoColor=white" alt="ABI arm64-v8a & armeabi-v7a" />
    <img src="https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 100%" />
    <img src="https://img.shields.io/badge/UI-Material%203%20Expressive-6750A4?style=for-the-badge" alt="Material 3 Expressive" />
  </p>

  <p align="center">
    <a href="https://www.paypal.com/paypalme/AzagraMac">
      <img src="https://img.shields.io/badge/Donate-PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white" alt="Donate with PayPal" />
    </a>
  </p>

  <p align="center">
    An immersive, ad-free, <b>60 FPS</b> <b>Android TV 14+</b> home screen built with <b>Jetpack Compose</b>, <b>Material 3 Expressive</b>, and <b>Compose for TV</b>.<br>
    Static zero-CPU wallpapers with 10 s TMDB rotation, native Jellyfin integration (no token needed), Material 3 Expressive OTA updater, glowing dock, WireGuard VPN badge, and NAND-friendly RAM caching.<br>
    Maintained by <a href="https://github.com/azagramac"><b>@azagramac</b></a>.
  </p>
</div>

---

## 🖼️ Live Screenshots (Nokia Streaming Box 8010)

| Prime Video (TMDB + 16:9 Ambient Backdrop) | Jellyfin (Local Library + Diagonal Poster Collage) |
| :---: | :---: |
| ![Prime Video Home](docs/assets/home-prime.png) | ![Jellyfin Home](docs/assets/home-jellyfin.png) |

| Disney+ (TMDB + Dual-Color Halo) | TDT Spain (Soft Brand Ambient Fallback) |
| :---: | :---: |
| ![Disney+ Home](docs/assets/home-disney.png) | ![TDT Spain Home](docs/assets/home-brand-fallback.png) |

---

## ✨ What's New in `v1.1.1`

### 🆕 Native Jellyfin (Zero Token / URL Required)
- **No Jellyfin API key or server URL to configure:** Reads directly from Android TV's native `TvProvider` (`READ_TV_LISTINGS`), controlled entirely from the Jellyfin app's own channel settings.
- **Smart ordering & filtering:** Prioritizes movies (`TYPE_MOVIE`) ahead of series, seasons, and episodes (`TYPE_TV_SERIES`, `TYPE_TV_SEASON`, `TYPE_TV_EPISODE`), keeps `WatchNext` entries with active playback progress, and drops unrelated types (e.g. music albums).
- **Zero flicker on app return:** Keeps the RAM preview cache intact when returning from other apps and uses a **`750 ms` debounced silent diff** on `ContentObserver` updates.

### 🔄 Built-In Material 3 Expressive OTA Updater
- **GitHub Releases OTA (`azagramac/androidtv-launcher`):** Checks once per device reboot **5 minutes after boot** (plus a `20 s` post-launch quiet window so cold start and navigation are never affected).
- **Branch-aware & downgrade-safe:** Stable builds follow `/releases/latest`; pre-release builds (`-testing`, `-develop`) follow newer pre-releases and offer **Update to stable** only when `stableVersionCode >= installedVersionCode`.
- **Expressive TV dialog:** Compact 1080p/4K-scaled modal with channel pill (**Stable** / **Pre-release**), clean summary text, D-Pad-friendly pill buttons, and **`LinearWavyProgressIndicator`** for download and installation.
- **Safe Android TV 14 install & automatic cleanup:** Checks `canRequestPackageInstalls()`, handles installer cancellation gracefully (never gets stuck), and removes residual `.apk` files from `cacheDir/ota_updates/` after the first frame.
- **NAND-friendly `.version` state file:** Tracks dismissal for 48 hours in `filesDir/.version` and writes to disk only when meaningful state fields change.

### 🎨 Static Idle Wallpapers, Clean Backdrops & Official Icon
- **Static wallpapers at rest (`0.0 %` idle CPU):** Removed the continuous Ken Burns animation loop; apps without TMDB backdrops render completely static with zero idle frame rendering.
- **Exclusive 10 s TMDB backdrop rotation:** Only streaming apps backed by TMDB (**Prime Video**, **Disney+**, **Netflix**, **Max**, etc.) rotate cleanly every `10 s` with a `500 ms` crossfade—resetting on any D-Pad input and cancelling when hidden.
- **No promotional text stretched behind the UI:** `TvProvider` thumbnails/posters are kept strictly inside carousel cards; full-screen backdrops only use clean 16:9 images from TMDB (falling back to soft brand art otherwise).
- **New official adaptive launcher icon:** Monochrome-ready (`mipmap-anydpi/`, zero legacy PNG bloat) and reused inside the OTA update dialog.

### ⚡ Lightweight Compose Cards & Instant 0–1 ms Cache
- **In-place carousel slot reuse:** `ContextualContentRow` uses positional `LazyRow` keys and a lightweight `Box` + `drawWithCache` card instead of `tv.material3.Surface`, cutting peak frame `draw` time from `~30–35 ms` down to **`0.4–4.9 ms`**.
- **Lightweight dock cards & off-UI halo baking:** `AppDockCard` replaces `tv.material3.Surface` with `Box` + `combinedClickable` and bakes its `96×64` SDF glow lazily on `Dispatchers.Default` only when focused.
- **Pre-baked `640×360` `RGB_565` → `HARDWARE` wallpapers:** Direct single-pass switch on D-Pad navigation (zero double-blit alpha overhead), keeping `Slow bitmap uploads = 0` and GPU memory around `20–24 MB`.
- **Full-package Baseline Profile:** `app/src/main/baseline-prof.txt` covers 100% of `dev.azagra.tvlauncher` and hot Compose/Coil paths so OTA updates compiled to `speed-profile` match near-`speed` smoothness.

---

## 📊 Verified Performance (Nokia Streaming Box 8010 · Mali-G31 MP2 · 1080p@60 Hz)

Measured under real ART **`speed-profile`** across Home (dock + carousel) and Apps (horizontal + vertical) D-Pad bursts with [`tools/bench.py`](tools/bench.py) (`dumpsys gfxinfo framestats`):

| Metric | `v1.0.1` B2 | `v1.1.0-testing.13` (baseline) | **`v1.1.1` (median)** | **`v1.1.1` (hot Run 3 / warm)** |
| --- | :---: | :---: | :---: | :---: |
| **Frames rendered (10 s)** | 509 | 595 | **586** | **586** |
| **Janky frames** | 2.63% | 6.61% | **4.52%** | **4.44%** *(3.60% warm)* |
| **Missed Vsync / Slow uploads** | 0 / 0 | 2 / 1 | **1 / 0** | **0 / 0** |
| **Total P50 / P90 / P95 / P99** | 20 / 23 / 26 / 53 ms | 23 / 36 / 53 / 109 ms | **20 / 34 / 42 / 85 ms** | **20 / 31 / 36 / 69 ms** *(20/25/30/61 warm)* |
| **GPU P50 / P90 / P95 / P99** | 10 / 13 / 14 / 15 ms | 11 / 14 / 15 / 4950 ms | **10 / 14 / 18 / 4950 ms** | **10 / 13 / 14 / 20 ms** *(10/13/13/14 warm)* |
| **GPU Memory** | 26.6 MB | 21.39 MB | **24.71 MB** | **21.49 MB** |
| **Cached preview latency** | 0–1 ms | 0–1 ms | **0–1 ms** | **0–1 ms** |

---

## 📋 Compatibility & Requirements

| Requirement | Supported Specification |
| --- | --- |
| **Android TV Version** | **Android TV 14+** (`minSdk = 34`, `targetSdk = 34`, `compileSdk = 37.1`) |
| **CPU Architecture (ABI)** | **`arm64-v8a`** & **`armeabi-v7a`** |
| **Target Hardware** | Android TV / Google TV boxes & TVs (profiled on Nokia Streaming Box 8010 / Amlogic S905X4-K / Mali-G31 MP2) |
| **Input** | Standard TV D-Pad remote (`OK`, `Menu`, `Long-Press OK`, `Back`, `Home`) |
| **Languages** | English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, Japanese |

---

## 📥 Download & Quick Install

1. Download the latest signed APK (+ `.sha256`) from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest).
2. Install via ADB and set as default Home screen (fully reversible back to `com.google.android.tvlauncher`):
   ```bash
   adb connect <TV_BOX_IP>:5555
   adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.1.1-release.apk
   adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
   adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
   adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
   ```
3. *(Optional)* Configure **TMDB** for streaming apps under **Settings → Content providers → TMDB API** ([guide](docs/PROVIDERS.md)). **Jellyfin works automatically** with no token once `READ_TV_LISTINGS` is granted and channels are enabled inside the Jellyfin app.

---

## 📚 Technical Documentation

| Document | Contents |
| --- | --- |
| **[Architecture & Benchmarks](docs/ARCHITECTURE.md)** | 3-layer Compose TV architecture, pre-baked GPU pipeline, static 10 s TMDB rotation, native Jellyfin `TvProvider`, OTA updater & `.version` state, NAND preservation, and benchmark history |
| **[Content Providers (Jellyfin & TMDB)](docs/PROVIDERS.md)** | How native Jellyfin works (no token needed), step-by-step TMDB API setup, backup/restore, and automatic `speed-profile` |
| **[ADB Deployment, OTA & Revert](docs/DEPLOYMENT.md)** | ADB install, `READ_TV_LISTINGS`, replacing/reverting `com.google.android.tvlauncher`, testing OTA via ADB, `TvLauncherDiag` logcat, and [`tools/bench.py`](tools/bench.py) |
| **[Building & CI/CD](docs/BUILDING.md)** | JDK 21 & Android SDK `37.1`, `TMDB_API_KEY` & keystore signing, automatic 3-channel naming (`testing`, `develop`, `release`), and monotonic `versionCode` |

---

## 🔒 Privacy & Status

- **Zero Ads · Zero Trackers · Zero Accounts:** External calls are strictly opt-in (optional TMDB API key and one-per-boot GitHub Releases OTA check).
- **Current Target Release:** `v1.1.1` (`master` for stable releases, `develop` for develop pre-releases, `feature/*` / `fix/*` / `hotfix/*` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
