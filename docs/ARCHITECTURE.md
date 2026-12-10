# Architecture & Technical Overview

Technical reference for **Android TV Launcher** (`dev.azagra.tvlauncher`), engineered for smooth 4K@60 Hz operation on Android TV 14+ devices (calibrated for Amlogic S905X4-K / Mali-G31 MP2 hardware such as the Nokia Streaming Box 8010).

## Build Stack & SDK Targets

| Component | Version / Value |
|---|---|
| `applicationId` / `namespace` | `dev.azagra.tvlauncher` |
| `minSdk` / `targetSdk` / `compileSdk` | `34` / `34` / `37.1` |
| Gradle / AGP / Kotlin | `9.8.2` / `9.5.0` / `2.4.21` |
| Compose BOM | `2026.11.01` |
| Material 3 / Compose for TV | `1.5.0` (`MotionScheme.expressive()`) / `1.1.0` |
| Image Loading | Coil 3 (`3.7.0`, OkHttp network fetcher) |
| Persistence | Jetpack DataStore Preferences (`1.1.7`) |
| TV Channels | `androidx.tvprovider` (`1.1.0`) |
| Dynamic Color | `androidx.palette` (`1.0.0`) |
| Startup Optimization | `androidx.profileinstaller` (`1.4.1`) + `app/src/main/baseline-prof.txt` |
| Supported ABIs | `arm64-v8a`, `armeabi-v7a` |

## Layered Architecture

The app uses manual dependency injection (`TvLauncherContainer`) to avoid DI framework startup overhead on low-power TV CPUs. All repositories operate on `ApplicationContext`.

```text
TvLauncherApp (Manual DI + Coil 3 SingletonImageLoader)
 └─ TvLauncherContainer
     ├─ TvAppRepository         PackageManager (IO) + ACTION_PACKAGE_* receiver + LruCache (icon/banner/accent)
     ├─ TvPreviewRepository     ContentResolver (IO, LIMIT 10) over TvContractCompat + ContentObserver
     ├─ NetworkStatusRepository Default NetworkCallback (Ethernet / Wi-Fi RSSI levels)
     ├─ SystemClockRepository   BroadcastReceiver (TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED)
     └─ TvSettingsStore         DataStore Preferences (pinned apps, icon style, toggles)
          │
          ▼
TvLauncherViewModel → StateFlow<TvLauncherUiState> (@Immutable) → TvLauncherRoot (Compose TV)
```

### Key Design Principles
- **100% Event-Driven:** Zero polling loops (`while(true)` or `delay()`). Installed apps, TV previews, clock, and network state update reactively via system callbacks and observers.
- **Zero Per-Frame Recomposition:** Ambient radial background color (`TvLauncherRoot`) and navigation pill animations (`TopBar`) read animated `State` exclusively inside `drawBehind` and `graphicsLayer`.
- **No Real-Time Blur:** Uses OLED dark `#07080B` canvas with Material 3 tonal surface elevation and vertical/radial gradients to sustain 60 FPS on Mali-G31 GPUs.
- **Memory & Focus Optimization:**
  - Focus changes are debounced (`190 ms`) before extracting `Palette` accent colors or querying `TvProvider` channels (`flatMapLatest` cancels stale queries).
  - Preview posters are decoded at `640×360` using `Bitmap.Config.RGB_565` (half the memory of `ARGB_8888`).
  - Coil 3 memory cache is capped at `15%` of process RAM and disk cache at `50 MB`.
- **Release Optimization:** R8 code shrinking (`isMinifyEnabled = true`), resource shrinking (`isShrinkResources = true`), and ART Baseline Profile (`baseline-prof.txt`).

## Supported Locales

Filtered in `androidResources.localeFilters`:
- `en` (default `values/`)
- `es`, `es-rES` (Castilian Spanish)
- `fr`, `de`, `pt`, `it`, `zh`, `ja`

## Backup Format

Settings export/import uses a versioned JSON file stored at:
```text
Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json
```
Handled by `TvBackupManager` with schema validation (`app`, `version`, `iconStyle`, `pinned`).
