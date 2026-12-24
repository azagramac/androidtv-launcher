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
    Full-screen contextual wallpapers, native Jellyfin &amp; TMDB release carousels, color-reactive glowing dock, WireGuard VPN indicator, built-in OTA updates, and NAND-friendly RAM caching.<br>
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

## ✨ Features

### 🎨 Immersive 3-Layer Material 3 Expressive Home
- **Full-Screen Dynamic Ambient Wallpaper:**
  - **Streaming Platforms (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime):** Adaptive HD/4K TMDB backdrops (`w1280` → `1280×720` up to QHD; `original` → `1920×1080` on real 4K surfaces) baked in `ARGB_8888` (zero banding) with dual readability scrims, anticipated preloading, and a `1200 ms` `FastOutSlowInEasing` alpha crossfade every `10 s` while idle.
  - **Jellyfin Local Media Server:** Tilted diagonal poster collage (`-14°`) generated directly from your local movies and series via Android TV's native `TvProvider`.
  - **Apps Without Feeds (YouTube, TDT Spain, TV, Google Play, Spotify):** Softly blends each app's official Leanback artwork in the upper-right over deep `#0B0E11`—zero clutter, zero boxes, zero *"Open app"* button.
- **Color-Reactive Glowing Dock & Unified App Grid:** Every app card displays a crisp dual-color gradient border (e.g., Jellyfin violet → cyan, Disney+ teal → green, Prime Video blue) and a subtle elliptical SDF outer glow contained cleanly inside dock spacing—zero neighbor tinting or square clipping.
- **Automatic Dark/Light Apps View:** The dedicated **Apps** tab uses a clean backdrop-free grid with **Automatic (solar)**, **Dark**, and **Light** theme modes selectable from Quick Settings.
- **Customizable & Multilingual:** Switch between **Rounded**, **Squircle**, and **Classic** card shapes. Localized in **8 languages** — English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, and Japanese.

### 📺 Contextual Carousels, Providers & D-Pad Ergonomics
- **Zero-Config Native Jellyfin or Direct Jellyfin API + Optional TMDB:** Configure your **Jellyfin server URL + API key** right from **Settings → Content providers → Jellyfin API Key** for instant `< 1 s` direct HTTP loading and fresh metadata (HTTP/HTTPS, default port `8096`). If left empty, Jellyfin falls back automatically to Android TV's native `TvProvider` (`READ_TV_LISTINGS`). Optional TMDB catalogs for streaming platforms are configured under **TMDB API Key**.
- **Smooth tvOS-Style Navigation & Move Mode:** Cushioned horizontal scrolling (`TvSmoothBringIntoViewSpec`) in **Home** and **Apps**, deterministic `DPAD_UP` / `DPAD_DOWN` navigation between dock, carousel, and top bar, and in-place dock reordering (**Move Mode**).
- **Compact Quick Settings & WireGuard VPN Badge:** Displays a green lock **`VPN`** badge next to the Wi-Fi/Ethernet icon **only when a VPN (`TRANSPORT_VPN` / WireGuard) is active**, plus direct system shortcuts (Network, All Apps, System Settings, auto-detected Developer Options) and one-click JSON backup/restore (`tv_launcher_backup.json`).
- **Built-In Material 3 Expressive OTA Updater:** Checks GitHub Releases once per reboot (5 minutes after boot + `20 s` post-launch quiet window), stays branch-aware and downgrade-safe, uses `LinearWavyProgressIndicator`, handles Android TV 14 install cancellation gracefully, and cleans up cached APKs automatically.

### ⚡ Verified 60 FPS Performance & NAND Flash Longevity
- **Pre-Baked Hardware Texture Pipeline & 0–1 ms RAM Fast-Path:** Adaptive full-screen wallpapers (`1280×720` up to QHD / `1920×1080` in 4K, `ARGB_8888` → `HARDWARE` in a `24 MiB` byte-budgeted RAM `LruCache`), off-UI SDF card halos (`96×64` `HARDWARE`), and lightweight `Box` + `drawWithCache` carousel/dock cards (`396×224` `RGB_565` `HARDWARE`) resolve cached previews synchronously in **`0–1 ms`** with zero debounce.
- **Static Idle Wallpapers (`0.0 %` CPU):** Zero continuous animation loops at rest; only TMDB-backed streaming apps rotate static backdrops every `10 s` with anticipated preloading and a **`1200 ms` `FastOutSlowInEasing` alpha-only crossfade**, while D-Pad navigation switches immediately with zero queued transitions and rotation cancels when backgrounded.
- **Per-App Isolation & Cold-Boot Self-Healing:** Parallel `SupervisorJob` prewarming, strict HTTP timeouts, RAM negative-cache cooldowns, and automatic recovery the instant Wi-Fi or Ethernet connects after a reboot.
- **Smart `MemoryTrimPolicy` & NAND Protection:** Isolated `StateFlow`s prevent root/dock recompositions, VRAM caches are freed only when backgrounded under pressure, Coil 3 runs **RAM-only** (`CachePolicy.DISABLED`), feedless apps cache `emptyList()` in RAM, and metadata/OTA state (`.version`) write to disk only when meaningful fields actually change.
- **R8 + Full-Package Baseline Profile:** Ships minified, resource-shrunk, and bundled with `baseline-prof.txt` covering hot Compose/Coil paths for automatic ART **`speed-profile`** compilation on Android 14.

---

## 🆕 What's New in `v1.1.4`

- **Adaptive HD/4K Ambient Wallpapers (Zero Banding):** Upgraded the background pipeline in `AmbientWallpaperLayer` & `TmdbCatalogRepository` from fixed `640×360 RGB_565` (`w780`) to surface-aware **`1280×720` (`TMDB w1280`)** on HD/FHD/QHD and **`1920×1080` (`TMDB original`)** on real 4K surfaces, baked in **`ARGB_8888`** (`HARDWARE`) to eliminate dark-scrim color banding while leaving carousel cards (`396×224 RGB_565 HARDWARE`) untouched.
- **Double-Buffered `1200 ms` Crossfade & Anticipated Preload:** Explicit `baseBitmap` / `nextBitmap` double buffering with `24 MiB` byte-budgeted RAM-only `LruCache` (`0` extra NAND writes), background preloading before the `10 s` deadline, and a `1200 ms` `FastOutSlowInEasing` alpha-only crossfade for automatic TMDB rotation — while manual D-Pad navigation remains instant (zero crossfade, zero queued transitions).
- **Android Lint Cleanup (27 → 6 informational warnings, 0 errors):** Removed redundant legacy `mipmap-{mdpi..xxxhdpi}` PNGs, `mipmap-anydpi-v26`, and unused `drawable/ic_launcher_vector.xml`, keeping adaptive `mipmap-anydpi/ic_launcher*.xml` with `<monochrome>`.
- **Previous `v1.1.3` / `v1.1.2` features retained:** Icon-only Home dock (`showLabel = false`), upgraded AndroidX/Kotlin `2.5.0` + Compose BOM `2026.12.00` stack, dual-mode Jellyfin (direct HTTP/HTTPS API + native `TvProvider` fallback), and Material 3 Expressive OTA updater.

---

## 📊 Verified Performance (Nokia Streaming Box 8010 · Mali-G31 MP2 · 1080p@60 Hz)

Measured under real ART **`speed-profile`** across Home (dock + carousel) and Apps (horizontal + vertical) D-Pad bursts using [`tools/bench.py`](tools/bench.py) (`--series 3 --settle 5`, `dumpsys gfxinfo framestats`):

| Metric | `v1.0.1` B2 | `v1.1.1` | `v1.1.2` | `v1.1.3` | **`v1.1.4`** *(TMDB `w1280`)* | Budget / Target |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Cold start** (`onWindowFocusChanged`) | 306 ms | 294 ms | 375 ms | 334 ms | **348 ms** | Fast boot |
| **Jellyfin cold poster load** | — | ~10–15 s | ~0.5–1.5 s ✅ | ~0.5–1.5 s ✅ | **~0.5–1.5 s** *(direct API)* ✅ | Instant |
| **Frames redrawn (burst)** | 509 | 559 | 479 | 483 | **503** | Smooth 60 Hz |
| **Janky frames** | 2.63% | 3.76% | 3.34% | 2.78% | **4.15%** *(S2: 3.97%)* | < 5.0% |
| **Missed Vsync / Slow uploads** | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | **0 / 0** ✅ | 0 / 0 |
| **Total P50 / P90 / P95 / P99** | 20 / 23 / 26 / 53 ms | 20 / 28 / 32 / 69 ms | 19 / 29 / 34 / 57 ms | 20 / 28 / 32 / 48 ms | **20 / 29 / 34 / 61 ms** ✅ | — |
| **GPU P50 / P90 / P95 / P99** | 10 / 13 / 14 / 15 ms | 11 / 13 / 13 / 14 ms | 9 / 12 / 13 / 13 ms | 10 / 13 / 13 / 14 ms | **10 / 13 / 13 / 14 ms** ✅ | ≤ 16.67 ms |
| **GPU Memory** | 26.60 MB | 20.08 MB | 23.86 MB | 23.53 MB | **31.66 MB** *(24 MiB HD cache)* | Stable VRAM |
| **Idle CPU / Extra NAND writes** | 0.0% / 0 | 0.0% / 0 | 0.0% / 0 | 0.0% / 0 | **0.0% / 0** ✅ | 0.0% / 0 |

*(Note: `Frames redrawn (burst)` is **not FPS** — Android only draws frames when content changes. `v1.1.4` maintains `GPU P95 = 13 ms / P99 = 14 ms` across all 3 consecutive series with `1280×720 ARGB_8888` TMDB wallpapers active, and renders the `1200 ms` automatic crossfade at `60 FPS` with `0` Missed Vsync and `2.70%` jank.)*

### Reproduce the benchmark
```bash
# Requires Python 3 + adb connected to your Android TV box
python3 tools/bench.py --serial <TV_BOX_IP>:5555 --series 3 --settle 5 --out bench-v1.1.4.json

# Optional: compare two saved benchmark runs side-by-side
python3 tools/bench.py --compare bench-base.json bench-v1.1.4.json
```
*(Add `--compile` only right after an `adb install -r` to trigger `speed-profile` immediately; Android 14 applies it automatically on idle. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#how-to-reproduce-the-benchmarks) for idle CPU checks and full details.)*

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

### Option 1: Direct `.apk` Install (No ADB Required)
1. Download the latest signed `.apk` from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest) and install it on your TV (e.g., via USB, *Downloader*, or *Send Files to TV*).
2. Open **Android TV Launcher** and **accept the TV listings permission (`READ_TV_LISTINGS`)** prompt on first launch (enables native Android TV channels for YouTube, Spotify, and Jellyfin when no API key is set).
3. Press the **Home** button on your remote and choose **Android TV Launcher → Always** *(if your TV firmware blocks the chooser, use Option 2 below)*.
4. **Automatic optimization:** Android 14 compiles the bundled Baseline Profile (`speed-profile`) automatically during the first idle cycle — no manual commands needed.
5. *(Optional)* Configure **Jellyfin API Key** and/or **TMDB API Key** under **Settings → Content providers** ([guide](docs/PROVIDERS.md)). Future updates arrive automatically via the **built-in OTA updater** and preserve all your settings.

### Option 2: Install via ADB (Power Users / Stock Launcher Override)
```bash
adb connect <TV_BOX_IP>:5555
adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.1.4-release.apk
adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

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
- **Current Target Release:** `v1.1.4` (`master` for stable releases, `develop` for develop pre-releases, `feature/*` / `fix/*` / `hotfix/*` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
