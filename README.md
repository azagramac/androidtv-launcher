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
    An immersive, ad-free, 60 FPS <b>Android TV 14+</b> home screen built with <b>Jetpack Compose</b>, <b>Material 3 Expressive</b>, and <b>Compose for TV</b>.<br>
    Full-screen contextual wallpapers, Jellyfin &amp; streaming news carousels, color-reactive glowing dock, and NAND-friendly RAM caching.<br>
    Maintained by <a href="https://github.com/azagramac"><b>@azagramac</b></a>.
  </p>
</div>

---

## 🖼️ Screenshots (Live on Nokia Streaming Box 8010)

| Prime Video (TMDB + Full-Screen Backdrop) | Jellyfin (Local Library + Diagonal Poster Collage) |
| :---: | :---: |
| ![Prime Video Home](docs/assets/home-prime.png) | ![Jellyfin Home](docs/assets/home-jellyfin.png) |

| Disney+ (TMDB + Teal/Green Dual Halo) | TDT Spain (Soft Brand Ambient Fallback) |
| :---: | :---: |
| ![Disney+ Home](docs/assets/home-disney.png) | ![TDT Spain Home](docs/assets/home-brand-fallback.png) |

---

## ✨ Features

### 🎨 Immersive 3-Layer Material 3 Expressive Home
- **Full-Screen Dynamic Ambient Wallpaper:**
  - **Streaming Platforms (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime):** Displays a high-contrast 16:9 backdrop of the featured or focused title with dual readability scrims.
  - **Jellyfin Local Media Server:** Renders a tilted diagonal poster collage (`-14°`) from your recently added movies & series.
  - **Apps Without Feeds (YouTube, TDT Spain, TV, Google Play, Utilities):** Blends each app's official Leanback artwork softly in the upper-right area over deep `#0B0E11`—zero clutter, zero boxes, zero *"Open app"* button.
- **Color-Reactive Glowing Dock & Unified App Grid:** Every app card features a crisp dual-color gradient border (e.g., Jellyfin violet → cyan, Disney+ teal → green, Prime Video blue) and a soft elliptical outer glow without square clipping or inner bleed.
- **Customizable Icon Styles & Multi-Language:** Switch between **Rounded**, **Squircle**, and **Classic** containers. Localized in **8 languages** — English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, and Japanese.

### 📺 Contextual Content Carousels & tvOS-Smooth D-Pad Ergonomics
- **Modular Content Providers (Built for Android TV 14):**
  - **Jellyfin Integration:** Connects directly to your local Jellyfin server (with `MediaContentProvider` fallback) to show recently added movies/series with playback progress bars and direct deep-linking into `StartupActivity`.
  - **TMDB Streaming Catalog (`es-ES` / `ES`):** Populates trending & new releases for Prime Video, Disney+, Netflix, Max, Apple TV+, and SkyShowtime even when Android TV 14 restricts `TvProvider` (`ACCESS_ALL_EPG_DATA`), launching direct media search/deep-links into each app.
- **Total Per-App Isolation:** Parallel `SupervisorJob` prewarming, short `2.5 s` HTTP timeouts with immediate socket cancellation on D-Pad move, and RAM negative-cache cooldowns (`60 s` NAS / `30 s` TMDB) so an unreachable NAS never blocks or delays other apps.
- **Smooth D-Pad Navigation & Move Mode:** `TvSmoothBringIntoViewSpec` for cushioned tvOS-style scrolling in **Home** and **Apps**, direct `DPAD_UP`/`DPAD_DOWN` between dock, carousel, and top bar, and in-place dock reordering (**Move Mode**).
- **Compact Quick Settings Drawer & Backup:** Network-aware shortcuts (Ethernet/Wi-Fi + automatic green **VPN** badge when WireGuard or any Android VPN is active), All Apps, System Settings, Developer Options (auto-detected), **in-app Jellyfin & TMDB configuration dialogs**, visual toggles, and atomic JSON backup/restore (`tv_launcher_backup.json`).

### ⚡ Engineered for Real 60 FPS on Modest TV GPUs & NAND Longevity
- **Pre-Baked Hardware Textures (Mali-G31 MP2 Tuned):**
  - Full-screen wallpapers (`960×540` `RGB_565` → `Bitmap.Config.HARDWARE`) and symmetric dual-color card halos (`128×84` `HARDWARE`, contained cleanly within dock spacing) are pre-baked off the main thread and cached in VRAM (`LruCache`), reducing GPU render time from `50.7 ms` to **`8.0 ms` median (`14.5 ms` P99)** with **`0` missed Vsyncs** on Nokia Streaming Box 8010.
  - Isolated `StateFlow`s (`accentColor`, `previewState`) ensure D-Pad focus changes never recompose the root or dock, and `MemoryTrimPolicy` releases VRAM caches only when backgrounded under memory pressure.
- **NAND Flash Protection:** Coil disk cache is disabled (`CachePolicy.DISABLED`, 25% RAM cache), feedless apps cache `emptyList()` in RAM, and JSON metadata caches only write to disk when content actually changes (24 h TMDB / 2 h Jellyfin TTL).
- **R8 + ART `speed-profile` Baseline Profile:** Ships minified, resource-shrunk, and verified with `assets/dexopt/baseline.prof` for sub-300 ms cold starts.

### 🔒 Ad-Free & Private
- **Zero Ads, Zero Sponsored Rows, Zero Trackers:** No Google account or telemetry required. External calls are strictly opt-in (your own local Jellyfin server and optional TMDB API key).

---

## 📋 Compatibility & Requirements

| Requirement | Supported Specification |
|---|---|
| **Android TV Version** | **Android TV 14+** (`minSdk = 34`, `targetSdk = 34`, `compileSdk = 37.1`) |
| **CPU Architecture (ABI)** | **`arm64-v8a`** & **`armeabi-v7a`** |
| **Target Hardware** | Android TV / Google TV boxes & TVs (verified at 60 Hz on Nokia Streaming Box 8010 / Amlogic S905X4-K / Mali-G31 MP2) |
| **Input** | Standard TV D-Pad remote (`OK`, `Menu`, `Long-Press OK`, `Back`, `Home`) |

---

## 📥 Download & Installation

- **GitHub Releases (Signed APK + SHA-256):** Download the latest signed APK from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest) and install via ADB or a file manager.
- **Set as Default Launcher / Revert / `speed-profile`:** Follow the full ADB guide in [**`docs/DEPLOYMENT.md`**](docs/DEPLOYMENT.md).

---

## 📚 Technical Documentation

| Document | Contents |
|---|---|
| **[Architecture & Performance](docs/ARCHITECTURE.md)** | 3-layer UI, manual DI (`TvLauncherContainer`), isolated Jellyfin/TMDB providers, pre-baked GPU pipeline, NAND preservation, live `gfxinfo` benchmarks, and backup schema |
| **[Content Providers (Jellyfin & TMDB)](docs/PROVIDERS.md)** | Step-by-step guide to obtain Jellyfin & TMDB API keys, configure them directly from Quick Settings, and how automatic `speed-profile` works |
| **[ADB Deployment, Profiling & Revert](docs/DEPLOYMENT.md)** | ADB install, replacing/reverting `com.google.android.tvlauncher`, ART `speed-profile`, `TvLauncherDiag` logcat, and `tools/bench.py` A/B benchmarking |
| **[Building & CI/CD](docs/BUILDING.md)** | JDK 21 & Android SDK `37.1`, `TMDB_API_KEY` & signing setup, Baseline Profile verification, and GitHub Actions release pipeline |

---

## 🧭 Project Status & Maintainer

- **Current Version:** `v1.0.0` — actively maintained (`master` for stable releases, `develop` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
