# Architecture & Performance Reference

Technical documentation for **Android TV Launcher** (`dev.azagra.tvlauncher`), engineered for **60 Hz / 60 FPS (< 16.67 ms/frame)** operation on Android TV 14+ devices — specifically profiled and tuned on the **Nokia Streaming Box 8010** (Amlogic S905X4-K, Mali-G31 MP2, 4 GB RAM, `1920×1080 @ 60.00 Hz`).

---

## Build Stack & SDK Targets

| Component | Version / Value |
|---|---|
| `applicationId` / `namespace` | `dev.azagra.tvlauncher` |
| `minSdk` / `targetSdk` / `compileSdk` | `34` / `34` / `37.1` |
| Gradle / AGP / Kotlin | `9.8.2` / `9.5.0` / `2.4.21` |
| Compose BOM | `2026.11.01` |
| Material 3 / Compose for TV | `1.5.0` (`MotionScheme.expressive()`) / `1.1.0` |
| Image Loading | Coil 3 (`3.7.0`, OkHttp fetcher, RAM-only cache) |
| Persistence | Jetpack DataStore Preferences (`1.1.7`) |
| TV Channels | `androidx.tvprovider` (`1.1.0`) |
| Dynamic Color | `androidx.palette` (`1.0.0`) |
| Startup & AOT | `androidx.profileinstaller` (`1.4.1`) + `app/src/main/baseline-prof.txt` |
| Supported ABIs | `arm64-v8a`, `armeabi-v7a` |

---

## Layered Architecture

The app uses manual dependency injection (`TvLauncherContainer`) for minimal cold-start latency (~297 ms to window focus). All repositories operate strictly on `ApplicationContext`.

```text
TvLauncherApp (Manual DI + Coil 3 RAM-Only SingletonImageLoader)
 └─ TvLauncherContainer
     ├─ TvAppRepository          PackageManager (IO, load-once + ACTION_PACKAGE_* receiver) + LruCache (icon/banner/accent pair)
     ├─ TvPreviewRepository      Isolated modular feeds: Jellyfin REST API -> TvProvider (guarded) -> TMDB -> RAM LruCache
     │   └─ TmdbCatalogRepository  Parallel /discover/tv + /discover/movie (watch_region=ES, es-ES)
     ├─ NetworkStatusRepository  Default NetworkCallback (Ethernet / Wi-Fi RSSI) + TRANSPORT_VPN callback (WireGuard)
     ├─ SystemClockRepository    BroadcastReceiver (TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED)
     └─ TvSettingsStore          DataStore Preferences (no-op guarded writes)
          │
          ▼
TvLauncherViewModel
 ├─ state: StateFlow<TvLauncherUiState>        (Structural state: tab, apps, pinned, settings, clock, network)
 ├─ accentColor: StateFlow<Int>                (Hot focus state -> only AmbientWallpaperLayer, TopBarSection, ContextualContentRow)
 └─ previewState: StateFlow<PreviewUiState>    (Hot preview state -> only AmbientWallpaperLayer, ContextualContentRow)
          │
          ▼
TvLauncherRoot (3-Layer Compose TV UI)
 ├─ Layer 1: AmbientWallpaperLayer  (Single pre-baked 960×540 RGB_565 -> HARDWARE texture blit)
 ├─ Layer 2: TopBar + ContextualContentRow (16:9 horizontal carousel, 4 visible + 5th peeking)
 └─ Layer 3: AppDock / AppGrid      (Unified AppDockCard with pre-baked 128×84 HARDWARE dual glow)
```

---

## Real 60 FPS GPU & Compose Pipeline (Mali-G31 MP2)

### 1. Eliminating Full-Screen Shader Overdraw (`AmbientWallpaperLayer.kt`)
On Mali-G31 MP2 at `1920×1080` (`2.07M` pixels), executing 5 full-screen passes (base + radial gradient `sqrt()` + rotated 12-poster collage + vertical scrim + horizontal scrim) on every frame of dock animation took **`50.7 ms` GPU/frame**.

**Solution:**
- `AmbientWallpaperLayer` bakes the complete wallpaper composition **once per `(target, accentColor)`** on `Dispatchers.Default` into a **`960×540` `Bitmap.Config.RGB_565`** bitmap, copies it to **`Bitmap.Config.HARDWARE`** (pure VRAM, ~1 MB each), and caches up to `12` entries in RAM (`LruCache`).
- During D-Pad animations, Compose renders **a single opaque `Image` blit** (`ContentScale.FillBounds`, `FilterQuality.Low`) with zero `Crossfade` offscreen FBOs (`saveLayer`) and zero per-frame gradient shaders.

### 2. Pre-Baked Dual-Color Card Glow (`AppRow.kt`)
- Each focused `AppDockCard` pre-bakes its symmetric dual-color elliptical aura (`primaryColor` at `40%` + `secondaryColor` at `60%`, `rX = 40%` fading cleanly to `0x00000000` at the bitmap border) into a **`128×84` `ARGB_8888` → `HARDWARE`** texture cached in `cardGlowCache` (`LruCache(32)`, ~42 KB each).
- `spreadX = 14.dp` (`spreadY = 20.dp`) keeps the glow strictly inside the `14.54.dp` gap between the `1.07×` focused card and its neighbors (`20.dp` spacing), preventing any Z-order tinting on adjacent white cards.
- `drawWithCache` / `onDrawWithContent` draws the cached halo with a single bilinear `drawImage(..., alpha = g)` and a `2.5.dp` gradient `drawRoundRect` border, with **zero allocations and zero recompositions per frame**.
- Focus scale (`spring(dampingRatio = 0.85f, stiffness = 520f)`) and scroll (`TvSmoothBringIntoViewSpec`) are calibrated for 60 Hz (`16.67 ms`).

### 3. Zero Root/Dock Recompositions on D-Pad Move
- Splitting `accentColor` and `previewState` out of `TvLauncherUiState` into dedicated `StateFlow`s guarantees that moving Left/Right in `AppDock` or `AppGrid` **never recomposes `TvLauncherRoot` or the list container**.
- Bidirectional D-Pad `up`/`down` targets are resolved dynamically via lambdas inside `focusProperties`.
- `TvAppRepository.setUiVisible(true)` adopts the `forkyhome-launcher` pattern: skips reloading `PackageManager` on `onStart` if already loaded and no package broadcast occurred.
- **Smart Memory Trim (`MemoryTrimPolicy.kt`):** `TvLauncherApp.onTrimMemory()` never evicts pre-baked VRAM wallpaper or glow caches while Home is visible (`isHomeVisible == true`); it only releases them when backgrounded under memory pressure (`TRIM_MEMORY_BACKGROUND` / `RUNNING_LOW` / `RUNNING_CRITICAL`).

### Verified Live Telemetry (Nokia Streaming Box 8010, `1920×1080 @ 60 Hz`)

Measured via `adb shell dumpsys gfxinfo dev.azagra.tvlauncher framestats` across an identical 10-second Home (dock + carousel) and Apps (horizontal + vertical) D-Pad burst with ART `speed-profile`:

| Metric | Build 15 (Live Shaders) | Build 19 (Pre-Baked Hardware, 2 series) | Improvement |
|---|---:|---:|---|
| **Frames rendered (10 s burst)** | 261 | **410.5** | **+57%** |
| **Janky frames** | 87.36% | **9.39%** | **9.3× lower** |
| **Missed Vsync** | 140 | **0.0** | **100% eliminated** |
| **Slow bitmap uploads** | 1 | **0.0** | **0 uploads** |
| **GPU P50 / P90 / P95 / P99** | > 50 ms | **8.0 / 12.0 / 13.5 / 14.5 ms** | **100% of GPU frames ≤ 16 ms** |
| **Total P50 / P90 / P99** | 85 / 121 / 150 ms | **18.0 / 26.5 / 54.5 ms** | **4.7× faster median** |
| **Cold start to focus** | ~300 ms | **301 ms** | `speed-profile` AOT |

---

## Per-App Isolation & Fault Tolerance

- **Parallel Prewarming (`SupervisorJob` + `supervisorScope`):** Jellyfin and all installed/pinned TMDB providers warm in parallel on startup (~10 ms from cache); a down NAS never blocks Prime Video, Disney+, or Netflix.
- **Strict Timeouts & Real Socket Cancellation:**
  - Jellyfin HTTP (`Authorization: MediaBrowser Token="..."`): `connect = 1.5 s`, `read = 2.0 s`, `withTimeoutOrNull(2.5 s)` with `conn.disconnect()` on coroutine cancellation (`flatMapLatest`), plus a **`60 s` RAM negative-cache cooldown** if unreachable.
  - TMDB (`/3/discover/tv` + `/3/discover/movie` in parallel, `w780` backdrops): `connect = 1.8 s`, `read = 2.2 s`, `withTimeoutOrNull(2.6 s)`, plus a **`30 s` RAM negative-cache cooldown** on failure.
  - Android TV 14 `TvProvider` `SecurityException` is isolated in its own `runCatching` and sets `tvProviderDenied = true` once so it never aborts TMDB or spams `logcat`.
- **0 ms RAM Fast-Path:** `TvPreviewRepository.peekCached()` resolves cached apps (including `emptyList()` for feedless apps like YouTube, TDT Spain, TV, Spotify, Play Store) synchronously in `0 ms`. Uncached apps immediately show `AmbientBrandOnly` while loading in the background so stale backdrops from the previous app never linger.

---

## NAND Flash Preservation

Designed to minimize eMMC/NAND wear on streaming boxes:
1. **Coil 3 RAM-Only Cache (`TvLauncherApp.kt`):** Disk cache is disabled (`.diskCache { null }` + `CachePolicy.DISABLED`); RAM cache is set to **25%** of process heap.
2. **Change-Only Disk Persistence:** `jellyfin_latest_cache.json` (TTL `2 h`) and `tmdb_provider_<id>_cache.json` (TTL `24 h`) compare the serialized JSON payload before writing and skip disk I/O when unchanged.
3. **No-Op Write Guards:** `TvSettingsStore` only mutates DataStore keys when the new value differs; `TvBackupManager.export()` skips writing if the existing backup file is already identical and uses atomic temp-file replacement to avoid `EACCES`.

---

## Supported Locales & Backup Format

Filtered in `androidResources.localeFilters`: `en` (default), `es`, `es-rES`, `fr`, `de`, `pt`, `it`, `zh`, `ja`.

Settings export/import uses a versioned JSON file at:
```text
Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json
```
Schema fields validated by `TvBackupManager`: `app`, `version`, `iconStyle`, `showContentPreview`, `showNonTvApps`, `pinned`, plus optional `jellyfinUrl`, `jellyfinApiKey`, `jellyfinUserId`, `tmdbApiKey`.
