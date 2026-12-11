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
    Full-screen contextual wallpapers, Jellyfin &amp; streaming release carousels, color-reactive glowing dock, WireGuard VPN indicator, and NAND-friendly RAM caching.<br>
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

## ✨ Highlights

### 🎨 Immersive 3-Layer Material 3 Expressive Home
- **Full-Screen Dynamic Ambient Wallpaper:**
  - **Streaming Platforms (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime):** Shows a 16:9 backdrop of the featured or focused title with dual readability scrims.
  - **Jellyfin Local Media Server:** Renders a tilted diagonal poster collage (`-14°`) from your recently added movies and series.
  - **Apps Without Feeds (YouTube, TDT Spain, TV, Google Play, Spotify):** Blends each app's official Leanback artwork softly in the upper-right over deep `#0B0E11`—zero clutter, zero boxes, zero *"Open app"* button.
- **Color-Reactive Glowing Dock & Unified App Grid:** Every app card displays a crisp dual-color gradient border (e.g., Jellyfin violet → cyan, Disney+ teal → green, Prime Video blue) and a balanced elliptical outer glow contained cleanly within dock spacing—zero neighbor tinting or square clipping.
- **Customizable & Multilingual:** Switch between **Rounded**, **Squircle**, and **Classic** card shapes. Localized in **8 languages** — English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, and Japanese.

### 📺 Contextual Carousels, In-App Provider Setup & D-Pad Ergonomics
- **Configure Jellyfin & TMDB Directly on TV:** Enter your Jellyfin server URL/API key and TMDB API key/token right from **Quick Settings → Content providers** (works smoothly with the Google TV phone remote keyboard)—no JSON editing or ADB needed.
- **Total Per-App Isolation & Cold-Boot Self-Healing:** Parallel `SupervisorJob` prewarming, strict `2.5 s` HTTP timeouts with immediate socket cancellation, RAM negative-cache cooldowns (`60 s` NAS / `30 s` TMDB), and automatic image/feed recovery the instant Wi-Fi or Ethernet connects after a reboot.
- **Smooth tvOS-Style Navigation & Move Mode:** Cushioned scrolling (`TvSmoothBringIntoViewSpec`) in **Home** and **Apps**, direct `DPAD_UP`/`DPAD_DOWN` between dock, carousel, and top bar, and in-place dock reordering (**Move Mode**).
- **Compact Quick Settings & WireGuard VPN Badge:** Shows a compact green lock **`VPN`** badge next to the Wi-Fi/Ethernet icon **only when a VPN (`TRANSPORT_VPN` / WireGuard) is active**, plus direct system shortcuts (Network, All Apps, System Settings, auto-detected Developer Options) and one-click JSON backup/restore (`tv_launcher_backup.json`).

### ⚡ Verified 60 FPS on Modest TV GPUs & NAND Flash Longevity
- **Pre-Baked Hardware Texture Pipeline & 0–1 ms RAM Fast-Path:** Full-screen wallpapers (`960×540` `RGB_565` → `HARDWARE` with `170 ms` zero-FBO, zero-overdraw blend), subtle SDF card halos (`96×64` `HARDWARE`), and a fixed-height zero-bounce `120 ms` contextual carousel resolve cached app previews synchronously in **`0–1 ms`** (zero debounce) with proactive Coil `MemoryCache` thumbnail prewarming.
- **Zero Root/Dock Recompositions & Smart `MemoryTrimPolicy`:** Isolated `StateFlow`s keep D-Pad moves off the root composable, and VRAM caches are released only when backgrounded under memory pressure—never while Home is on screen.
- **NAND Flash Protection:** Coil 3 runs **RAM-only** (`CachePolicy.DISABLED`, 25% heap cache), feedless apps cache `emptyList()` in RAM, and JSON metadata writes to disk only when content actually changes (24 h TMDB / 2 h Jellyfin TTL).
- **R8 + Automatic ART `speed-profile`:** Ships minified, resource-shrunk, and bundled with `assets/dexopt/baseline.prof` (`androidx.profileinstaller`), automatically compiled to `speed-profile` by Android 14 on first idle.

---

## 📊 Verified Performance (Nokia Streaming Box 8010 · Mali-G31 MP2 · 1080p@60 Hz)

Measured across an identical Home (dock + carousel) and Apps (horizontal + vertical) D-Pad burst with [`tools/bench.py`](tools/bench.py) (`dumpsys gfxinfo framestats`):

| Metric | Initial Baseline (Build 13) | Pre-Baked GPU (`v1.0.1` · Build 2) | Improvement |
| --- | :---: | :---: | :---: |
| **Frames rendered (10 s)** | 261 *(Build 15)* | **509** | **+95%** |
| **Janky frames** | 85.96% | **2.63%** *(2.14% hot)* | **32.7× – 40.2× lower** |
| **Missed Vsync** | 140 *(Build 15)* | **0** | **100% eliminated** |
| **Slow bitmap uploads** | 2 *(Build 14)* | **0** | **0 uploads** |
| **Total P50 / P90 / P95 / P99** | 113 / 212 / 267 / 400 ms | **20 / 23 / 26 / 53 ms** | **5.7× – 10.3× faster** |
| **GPU P50 / P90 / P95 / P99** | > 50 ms *(Build 15)* | **10 / 13 / 14 / 15 ms** | **99.8% ≤ 15 ms · 60 FPS** |
| **Cached preview latency** | ~100 ms *(debounce)* | **0–1 ms** | **RAM sync hit** |

---

## 📋 Compatibility & Requirements

| Requirement | Supported Specification |
| --- | --- |
| **Android TV Version** | **Android TV 14+** (`minSdk = 34`, `targetSdk = 34`, `compileSdk = 37.1`) |
| **CPU Architecture (ABI)** | **`arm64-v8a`** & **`armeabi-v7a`** |
| **Target Hardware** | Android TV / Google TV boxes & TVs (profiled on Nokia Streaming Box 8010 / Amlogic S905X4-K / Mali-G31 MP2) |
| **Input** | Standard TV D-Pad remote (`OK`, `Menu`, `Long-Press OK`, `Back`, `Home`) |

---

## 📥 Download & Quick Install

1. Download the latest signed APK (+ `.sha256`) from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest).
2. Install via ADB and set as default Home screen (fully reversible back to `com.google.android.tvlauncher`):
   ```bash
   adb connect <TV_BOX_IP>:5555
   adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.0.1-release.apk
   adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
   adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
   ```
3. *(Optional)* Configure **Jellyfin** and **TMDB** directly on the TV under **Settings → Content providers** ([step-by-step guide](docs/PROVIDERS.md)).

---

## 📚 Technical Documentation

| Document | Contents |
| --- | --- |
| **[Architecture & Benchmarks](docs/ARCHITECTURE.md)** | 3-layer Compose TV architecture, manual DI (`TvLauncherContainer`), pre-baked GPU pipeline, NAND preservation, `MemoryTrimPolicy`, and full Build 13 → `v1.0.1` benchmark history |
| **[Content Providers (Jellyfin & TMDB)](docs/PROVIDERS.md)** | Step-by-step guide to obtain Jellyfin & TMDB keys, configure them from Quick Settings, and how automatic `speed-profile` works |
| **[ADB Deployment, Profiling & Revert](docs/DEPLOYMENT.md)** | ADB install, replacing/reverting `com.google.android.tvlauncher`, `speed-profile`, `TvLauncherDiag` logcat, and automated A/B benchmarking with [`tools/bench.py`](tools/bench.py) |
| **[Building & CI/CD](docs/BUILDING.md)** | JDK 21 & Android SDK `37.1`, `TMDB_API_KEY` & keystore signing, Baseline Profile verification, and GitHub Actions release workflow |

---

## 🔒 Privacy & Status

- **Zero Ads · Zero Trackers · Zero Accounts:** External calls are strictly opt-in (your own local Jellyfin server and optional TMDB API key).
- **Current Version:** `v1.0.1` (`master` for stable releases, `develop` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
