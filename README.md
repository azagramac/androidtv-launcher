<div align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_ota.png" width="96" height="96" alt="Android TV Launcher" />

  <h1>Android TV Launcher</h1>

  <p>
    A clean, ad-free home screen for <strong>Android TV 14+</strong> built with
    <strong>Jetpack Compose</strong> and <strong>Material 3 Expressive</strong>.<br />
    Adaptive HD/4K ambient wallpapers, Jellyfin &amp; TMDB release carousels, built-in OTA updates, and quiet 60 Hz performance.
  </p>

  <p>
    <a href="https://github.com/azagramac/androidtv-launcher/releases/latest"><img src="https://img.shields.io/github/v/release/azagramac/androidtv-launcher?sort=semver&style=flat-square&logo=github&label=Release&color=a9d804" alt="Latest Release" /></a>
    <a href="https://github.com/azagramac/androidtv-launcher/actions/workflows/release.yml"><img src="https://img.shields.io/github/actions/workflow/status/azagramac/androidtv-launcher/release.yml?style=flat-square&logo=githubactions&logoColor=white&label=CI" alt="CI Status" /></a>
    <a href="https://github.com/azagramac/androidtv-launcher/releases"><img src="https://img.shields.io/github/downloads/azagramac/androidtv-launcher/total?style=flat-square&logo=android&logoColor=white&label=Downloads&color=356ac3" alt="Downloads" /></a>
    <img src="https://img.shields.io/badge/Android%20TV-14%2B%20(API%2034)-2a8642?style=flat-square&logo=android&logoColor=white" alt="Android TV 14+" />
    <img src="https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <p>
    <a href="https://www.paypal.com/paypalme/AzagraMac"><img src="https://img.shields.io/badge/Donate-PayPal-00457C?style=flat-square&logo=paypal&logoColor=white" alt="Donate via PayPal" /></a>
  </p>
</div>


---

## 🖼️ Screenshots

| TMDB Ambient Backdrop | Local Library & Poster Collage |
| :---: | :---: |
| ![Prime Video Home](docs/assets/home-prime.png) | ![Jellyfin Home](docs/assets/home-jellyfin.png) |

| Dual-Color Focus Halo | Ambient Brand Fallback |
| :---: | :---: |
| ![Disney+ Home](docs/assets/home-disney.png) | ![TDT Spain Home](docs/assets/home-brand-fallback.png) |

| WireGuard VPN Status Badge | Quick Settings & Active Tunnel |
| :---: | :---: |
| ![WireGuard Home Badge](docs/assets/home-wireguard.png) | ![WireGuard Quick Settings](docs/assets/quick-settings-wireguard.png) |

---

## ✨ Features

### 🎨 Interface & Design
- **Adaptive Full-Screen Wallpapers:** Displays clean 16:9 artwork scaled to the actual rendering surface (`1280×720` up to QHD, `1920×1080` on native 4K surfaces) in `ARGB_8888` to avoid banding in dark gradients.
  - **Streaming apps** (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime): Optional TMDB backdrops with anticipated preloading and a subtle `1200 ms` crossfade every `10 s` while idle.
  - **Jellyfin:** Tilted diagonal poster collage (`-14°`) built from your local library.
  - **Apps without feeds** (YouTube, TDT Spain, Spotify, etc.): Soft brand-colored ambient backdrop over deep `#0B0E11`.
- **Clean Icon-Only Dock & Color-Reactive Halo:** App cards adapt their border and outer glow to each app's palette, keeping the Home screen uncluttered while showing full labels in the **Apps** grid.
- **Adaptive Themes & Personalization:** Choose between **Automatic (solar)**, **Dark**, and **Light** modes for the Apps view, switch card shapes (**Rounded**, **Squircle**, **Classic**), and reorder your dock directly with **Move Mode**.
- **8 Languages:** English, Spanish (Spain), French, German, Portuguese, Italian, Chinese, and Japanese.

### 📺 Content Providers & Everyday Utilities
- **Jellyfin (Direct API or Native Android TV):** Connect directly to your local Jellyfin server (**Settings → Content providers → Jellyfin API Key**, HTTP/HTTPS, default port `8096`) for instant loading, or leave it unconfigured to use Android TV's native `TvProvider` channel automatically.
- **Optional TMDB Catalogs:** Add a free TMDB API key (**Settings → Content providers → TMDB API Key**) to enable text-free backdrops and release carousels for major streaming platforms.
- **Quick Settings, WireGuard VPN & About:** Displays a compact **VPN** badge (with official WireGuard emblem when WireGuard is installed or active) next to the network icon only when a VPN is connected, provides a direct **WireGuard** shortcut in Quick Settings (`TvMainActivity`), includes an **About** screen (installed version, manual OTA update check, open-source licenses with versions, and GitHub link), and offers one-click JSON backup/restore (`tv_launcher_backup.json`).
- **Built-In OTA Updates:** Checks GitHub Releases once per reboot without affecting startup (plus manual on-demand checks from **Settings → About**), downloads and verifies updates in-app, and preserves all your settings across versions.
- **Private by Design:** No ads, no analytics, no accounts. External network requests are strictly limited to optional providers you configure and the per-boot OTA check.

---

## 📥 First-Time Installation & OTA Updates

You only need to install the `.apk` manually **once**. From that point on, **future updates are delivered automatically through the built-in OTA updater** while keeping your pinned apps, theme, and provider settings intact *(on the first OTA update, Android TV 14 will ask you to allow **Install unknown apps** for the launcher — see [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md#-permissions-overview) for all permissions)*.

1. Download the latest signed `.apk` from [**GitHub Releases**](https://github.com/azagramac/androidtv-launcher/releases/latest) and transfer it to your TV (USB drive, *Downloader*, or *Send Files to TV*).
2. Open the `.apk` to install it (allow **Install unknown apps** for your file manager if prompted).
3. Launch **Android TV Launcher** and grant the **TV listings (`READ_TV_LISTINGS`)** permission when prompted so native Android TV channels work out of the box.
4. Press the **Home** button on your remote and choose **Android TV Launcher → Always**.
5. *(Optional)* Open **Settings → Content providers** to configure **Jellyfin API Key** and/or **TMDB API Key** ([setup guide](docs/PROVIDERS.md)).

<details>
<summary><strong>💻 Alternative: Install or set as default via ADB</strong> (useful if your TV firmware blocks the Home chooser)</summary>

```bash
adb connect <TV_BOX_IP>:5555
adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.1.5-release.apk
adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) for disabling or reverting the stock launcher (`com.google.android.tvlauncher`).
</details>

---

## ⚡ Performance & Hardware Validation

All performance testing and tuning is carried out on real hardware: a **Nokia Streaming Box 8010** running **Android TV 14** (Amlogic S905X4-K, Mali-G31 MP2, `1920×1080 @ 60 Hz`) under Android's standard **`speed-profile`** compilation.

- **Steady 60 Hz frame pacing:** Pre-baked `HARDWARE` textures, reused carousel slots, and zero-coroutine cache hits keep GPU frame times well within the `16.67 ms` budget during rapid D-Pad navigation and `1200 ms` wallpaper crossfades.
- **Zero idle overhead:** No background animation loops at rest (`0.0%` CPU idle), and automatic rotation pauses immediately when the launcher moves to the background.
- **Flash-friendly caching:** Images are cached strictly in RAM (`24 MiB` byte-budgeted LRU for wallpapers, Coil disk cache disabled) to avoid unnecessary writes to internal NAND storage.
- **Automatic AOT optimization:** Ships with a bundled `baseline-prof.txt` so Android 14 compiles hot paths automatically during idle without requiring manual commands.

For complete version-by-version benchmark tables, profiling methodology, and reproduction scripts (`tools/bench.py`), see [**docs/ARCHITECTURE.md**](docs/ARCHITECTURE.md).

---

## 📋 Requirements

| Requirement | Specification |
| --- | --- |
| **OS** | Android TV 14+ (`minSdk 34`, `targetSdk 34`) |
| **Architectures** | `arm64-v8a`, `armeabi-v7a` |

---

## 📚 Documentation

| Guide | Summary |
| --- | --- |
| [**Architecture & Benchmarks**](docs/ARCHITECTURE.md) | 3-layer Compose TV design, wallpaper & GPU pipeline, NAND preservation, and full Nokia 8010 benchmark history |
| [**Content Providers (Jellyfin & TMDB)**](docs/PROVIDERS.md) | Direct Jellyfin API setup, native `TvProvider` fallback, TMDB API key walkthrough, and backup/restore |
| [**Deployment, OTA & Revert**](docs/DEPLOYMENT.md) | First-time setup, ADB commands, replacing/reverting the stock launcher, OTA diagnostics, and profiling |
| [**Building & CI/CD**](docs/BUILDING.md) | Local build prerequisites (JDK 21, Android SDK `37.1`), signing, and 3-channel GitHub Actions releases |

---

<p align="center">
  <img src="https://developer.android.com/static/images/brand/android-head_3D.svg" width="100" alt="Android" />
  <h4 align="center">Powered by Android</h4>
</p>
