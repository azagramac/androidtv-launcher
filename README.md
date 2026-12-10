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
    A fast, ad-free, minimalist <b>Android TV 14+</b> home screen built with <b>Jetpack Compose</b>, <b>Material 3 Expressive</b>, and <b>Compose for TV</b>.<br>
    Designed for fluid 4K@60 Hz living-room navigation with ambient app-driven colors, live content previews, and zero bloat.<br>
    Maintained by <a href="https://github.com/azagramac"><b>@azagramac</b></a>.
  </p>
</div>

---

## ✨ Features

### 🎨 Material 3 Expressive
- **True OLED Dark Aesthetic:** Deep `#07080B` canvas with Material 3 tonal surface elevation—zero clutter, zero sponsored banners, and crisp readability from the couch.
- **Dynamic Ambient Glow:** Automatically extracts the dominant color of the focused app (`Palette`) and smoothly animates a subtle radial ambient glow behind the home screen.
- **Expressive Motion Physics:** Uses Material 3 `MotionScheme.expressive()` with bouncy spring navigation pills, smooth focus scaling, and a fluid slide-in Settings drawer.
- **Customizable Icon Styles:** Switch between **Rounded**, **Squircle**, and **Classic** uniform app containers to keep every icon clean and balanced.
- **Multi-Language Support:** Built-in localization for **8 languages** — English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, and Japanese.

### 📺 Smart Home, Content Previews & D-Pad Ergonomics
- **Live Content Previews ("Continue Watching" & Latest):** Displays real Watch Next and channel programs from the focused app via `TvContractCompat`, with playback progress bars and instant deep-linking—or gracefully falls back to the app's Leanback banner with a direct *Open* button.
- **Clean Top Bar:** Minimalist navigation pills (**Home**, **Apps**, **Settings**) on the left; live **Ethernet / Wi-Fi signal strength** and **System Clock** on the right.
- **Pinned Favorites & Full App Grid:** Pin, unpin, and reorder your favorite apps on the Home dock, browse every installed TV app in an adaptive grid, and optionally reveal sideloaded mobile (non-TV) apps.
- **Quick Settings Drawer & Backup:** Direct shortcuts to real Android TV system settings (System, Display, Wi-Fi, All Apps), customization toggles, and one-click JSON backup/restore of your layout (`tv_launcher_backup.json`).

### ⚡ Engineered for Smooth 4K@60 Hz TV Performance
- **100% Event-Driven:** Zero background polling loops (`while(true)` / `delay()`). Apps, previews, clock, and network state update reactively via Android system callbacks and `ContentObserver`.
- **Zero-Jank Animations on Modest TV GPUs:** Calibrated for Amlogic / Mali-G31 class streaming boxes (such as the Nokia Streaming Box 8010)—focus and ambient transitions run in `graphicsLayer`/`drawBehind` with zero per-frame recompositions, no heavy real-time blur, debounced focus updates, and `RGB_565` poster decoding for half the RAM footprint.
- **R8 & ART Baseline Profile:** Ships minified and resource-shrunk with an embedded ART Baseline Profile (`androidx.profileinstaller`) for instant cold starts.

### 🔒 100% Offline, Ad-Free & Private
- **No Ads, No Recommendations, No Telemetry:** Takes back your TV home screen from promoted content carousels and tracking SDKs.
- **Zero Account Required:** Works completely offline out of the box—no cloud sync, no login, and no background data usage.

---

## 📋 Compatibility & Requirements

| Requirement | Supported Specification |
|---|---|
| **Android TV Version** | **Android TV 14+** (`minSdk = 34`, `targetSdk = 34`, `compileSdk = 37.1`) |
| **CPU Architecture (ABI)** | **`arm64-v8a`** & **`armeabi-v7a`** |
| **Target Hardware** | Android TV / Google TV boxes & TVs (tuned for 4K@60 Hz devices like Nokia Streaming Box 8010) |
| **Input** | Standard TV D-Pad remote (`OK`, `Menu`, `Long-Press OK`, `Back`, `Home`) |

---

## 📥 Download & Installation

- **GitHub Releases (Signed APK + SHA-256):** Download the latest signed APK from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest) and install it via ADB or your preferred file manager.
- **Set as Default Launcher / Revert:** See the full step-by-step ADB guide (replacing and restoring `com.google.android.tvlauncher`, granting TV preview permissions, and ART profile compilation) in [**`docs/DEPLOYMENT.md`**](docs/DEPLOYMENT.md).

---

## 📚 Technical Documentation

| Document | Contents |
|---|---|
| **[Architecture](docs/ARCHITECTURE.md)** | Layered architecture, manual DI (`TvLauncherContainer`), event-driven repositories, 4K@60 Hz Mali-G31 optimizations, locales, and backup schema |
| **[ADB Deployment & Revert](docs/DEPLOYMENT.md)** | ADB installation, `TvProvider` permissions, replacing `com.google.android.tvlauncher`, ART `speed-profile` compilation, revert commands, and remote shortcuts |
| **[Building & CI/CD](docs/BUILDING.md)** | JDK 21 & Android SDK `37.1` setup, Gradle tasks, `keystore.properties`, and GitHub Actions release pipeline |

---

## 🎯 Problem It Solves & What Sets It Apart

Modern Android TV and Google TV home screens have increasingly turned into ad billboards:

- **Stock launchers prioritize promoted content over your apps** — burying the apps you actually open every day under sponsored rows and heavy background carousels.
- **Many third-party launchers look dated or stutter at 4K** — sacrificing Material 3 polish or running unoptimized animations and real-time blurs that drop frames on modest TV GPUs.

**Android TV Launcher** puts your apps and content front and center in a clean, Material 3 Expressive interface engineered specifically for smooth 4K@60 Hz TV hardware—with zero ads, zero trackers, and instant responsiveness.

---

## 🧭 Project Status & Maintainer

- **Current Version:** `v1.0.0` — actively maintained (`master` for stable releases, `develop` for testing pre-releases).
- **Maintainer:** [@azagramac](https://github.com/azagramac)
