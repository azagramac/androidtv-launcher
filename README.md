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
  - **Streaming Platforms (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime):** Clean 16:9 TMDB backdrops with dual readability scrims and static `10 s` automatic rotation while idle.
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
- **Pre-Baked Hardware Texture Pipeline & 0–1 ms RAM Fast-Path:** Full-screen wallpapers (`640×360` `RGB_565` → `HARDWARE`), off-UI SDF card halos (`96×64` `HARDWARE`), and lightweight `Box` + `drawWithCache` carousel/dock cards resolve cached previews synchronously in **`0–1 ms`** with zero debounce.
- **Static Idle Wallpapers (`0.0 %` CPU):** Zero continuous animation loops at rest; only TMDB-backed streaming apps rotate static backdrops every `10 s` with a `500 ms` crossfade, resetting on any D-Pad input and cancelling when backgrounded.
- **Per-App Isolation & Cold-Boot Self-Healing:** Parallel `SupervisorJob` prewarming, strict HTTP timeouts, RAM negative-cache cooldowns, and automatic recovery the instant Wi-Fi or Ethernet connects after a reboot.
- **Smart `MemoryTrimPolicy` & NAND Protection:** Isolated `StateFlow`s prevent root/dock recompositions, VRAM caches are freed only when backgrounded under pressure, Coil 3 runs **RAM-only** (`CachePolicy.DISABLED`), feedless apps cache `emptyList()` in RAM, and metadata/OTA state (`.version`) write to disk only when meaningful fields actually change.
- **R8 + Full-Package Baseline Profile:** Ships minified, resource-shrunk, and bundled with `baseline-prof.txt` covering hot Compose/Coil paths for automatic ART **`speed-profile`** compilation on Android 14.

---

## 🆕 What's New in `v1.1.2`

- **Dual-Mode Jellyfin (Direct API priority + Native `TvProvider` fallback):**
  - When **Server URL + API Key** are set under **Settings → Content providers → Jellyfin server**, the launcher queries `/Users/{id}/Items/Latest` directly over HTTP/HTTPS (auto-defaults to port **`8096`** when omitted, respects any custom port, no example IP in the dialog).
  - Direct pre-resized HTTP posters (`maxWidth=480`/`240`) eliminate the `10–15 s` cold-start stall and `277–360 %` CPU spikes caused by `org.jellyfin.androidtv 0.20.2`'s `ImageProvider` (`AsyncTask` + `Bitmap.compress()`).
  - Offline-safe: strict timeouts (`2 s` connect / `2.5 s` read / `3 s` total), immediate socket cancellation, and a `60 s` RAM cooldown fallback to `AmbientBrandOnly` if the server is unreachable (never blocks the UI or spikes CPU).
  - When left unconfigured, it seamlessly falls back to native Android TV `TvProvider` (with silent `ContentObserver` diff on launcher resume).
- **Cleartext LAN support (`network_security_config.xml`):** Allows local `http://` Jellyfin servers alongside `https://`.
- **Backup & Restore:** Includes `jellyfinUrl` and `jellyfinApiKey` in `tv_launcher_backup.json`.
- **Jellyfin & Coil fixes from `v1.1.1` retained:** `_ID` ascending order for `TvProvider` fallback, isolated Coil `sw|...` poster cache keys, bounded collage fetching (`6` unique posters, `2` at a time), and `samePreviewList` without volatile `_ID`.
- **Earlier `v1.1.x` highlights retained:** Material 3 Expressive OTA updater (`LinearWavyProgressIndicator`, `.version` 48 h state, cancel recovery), static zero-CPU wallpapers with `10 s` TMDB-only rotation, official adaptive icon, lightweight `Box` cards, off-UI SDF halo baking, and `DPAD_DOWN` focus fix in provider dialogs.

---

## 📊 Verified Performance (Nokia Streaming Box 8010 · Mali-G31 MP2 · 1080p@60 Hz)

Measured under real ART **`speed-profile`** across Home (dock + carousel) and Apps (horizontal + vertical) D-Pad bursts using [`tools/bench.py`](tools/bench.py) (`--series 3 --settle 5`, `dumpsys gfxinfo framestats`):

| Metric | `v1.0.1` B2 | `v1.1.0-testing.13` | `v1.1.1` | **`v1.1.2`** | Budget / Target |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Cold start** (`onWindowFocusChanged`) | 306 ms | 287 ms | 294 ms | **375 ms** | Fast boot |
| **Jellyfin cold poster load** | — | ~15 s (`ImageProvider`) | ~10–15 s (`ImageProvider`) | **~0.5–1.5 s** *(direct API)* ✅ | Instant |
| **Frames rendered (10 s burst)** | 509 | 595 | 559 | **479** | Smooth 60 Hz |
| **Janky frames** | 2.63% | 6.61% | 3.76% | **3.34%** *(R3)* ✅ | < 5.0% |
| **Missed Vsync / Slow uploads** | 0 / 0 | 2 / 1 | 0 / 0 | **0 / 0** ✅ | 0 / 0 |
| **Total P50 / P90 / P95 / P99** | 20 / 23 / 26 / 53 ms | 23 / 36 / 53 / 109 ms | 20 / 28 / 32 / 69 ms | **19 / 29 / 34 / 57 ms** *(R3)* ✅ | — |
| **GPU P50 / P90 / P95 / P99** | 10 / 13 / 14 / 15 ms | 11 / 14 / 15 / 4950 ms | 11 / 13 / 13 / 14 ms | **9 / 12 / 13 / 13 ms** ✅ | ≤ 16.67 ms |
| **GPU Memory** | 26.60 MB | 21.39 MB | 20.08 MB | **23.86 MB** | Low VRAM |
| **Cached preview latency** | 0–1 ms | 0–1 ms | 0–1 ms | **0–1 ms** ✅ | 0–1 ms |

### Reproduce the benchmark
```bash
# Requires Python 3 + adb connected to your Android TV box
python3 tools/bench.py --serial <TV_BOX_IP>:5555 --series 3 --settle 5 --out bench-v1.1.2.json

# Optional: compare two saved benchmark runs side-by-side
python3 tools/bench.py --compare bench-base.json bench-v1.1.2.json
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
adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.1.2-release.apk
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
- **Current Target Release:** `v1.1.2` (`master` for stable releases, `develop` for develop pre-releases, `feature/*` / `fix/*` / `hotfix/*` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
