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
 └─ Layer 3: AppDock / AppGrid      (Unified AppDockCard with pre-baked 96×64 HARDWARE subtle SDF glow)
```

---

## Real 60 FPS GPU & Compose Pipeline (Mali-G31 MP2)

### 1. Eliminating Full-Screen Shader Overdraw (`AmbientWallpaperLayer.kt`)
On Mali-G31 MP2 at `1920×1080` (`2.07M` pixels), executing 5 full-screen passes (base + radial gradient `sqrt()` + rotated 12-poster collage + vertical scrim + horizontal scrim) on every frame of dock animation took **`50.7 ms` GPU/frame**.

**Solution:**
- `AmbientWallpaperLayer` bakes the complete wallpaper composition **once per `(target, accentColor)`** on `Dispatchers.Default` into a **`960×540` `Bitmap.Config.RGB_565`** bitmap, copies it to **`Bitmap.Config.HARDWARE`** (pure VRAM, ~1 MB each), and caches up to `12` entries in RAM (`LruCache`).
- During D-Pad animations, Compose renders **a single opaque `Canvas` blit** (`FilterQuality.Low`) without any redundant `.background()` fill underneath opaque `RGB_565` textures (saving `2.07M` pixels/frame of fillrate), and transitions between pre-baked `960×540` `HARDWARE` wallpapers via a **zero-FBO `170 ms` dual-blit alpha blend**—with zero `Crossfade` offscreen FBOs (`saveLayer`) and zero per-frame gradient shaders.
- **`ContextualContentRow` Zero-Bounce Fixed-Height Pipeline:** An invariant outer `Box` (`156.dp + 92.sp`) and always-reserved subtitle baselines prevent vertical re-layout across `RichContent` ↔ `RichContent` and `RichContent` ↔ `AmbientBrandOnly`. Transitions run purely in `graphicsLayer` (`120 ms` `FastOutSlowInEasing`, `0f → 1f` from `AmbientBrandOnly`, `0.72f → 1f` between `RichContent`, **`translationY = 0f`**) with zero `spring` bounce, persistent per-app `HashMap<String, LazyListState>`, and zero translucent card overdraw on feedless apps.

### 2. Pre-Baked Dual-Color Card Glow (`AppRow.kt`)
- Each focused `AppDockCard` pre-bakes a **diagonal-matched rounded-rectangle subtle SDF halo** (`primaryColor` top-left → `secondaryColor` bottom-right, identical to `activeBorderBrush`) into a **`96×64` `ARGB_8888` → `HARDWARE`** texture cached in `cardGlowCache` (`LruCache(32)`, ~24 KB each, peak alpha `0.34f`, `pow(2.6)` falloff).
- `spreadX = 13.dp` (`spreadY = 20.dp`) delivers a refined, uniform luminous aura around all 4 rounded corners while fading cleanly to `0x00000000` before touching adjacent cards (`20.dp` spacing) or the `36.dp` top padding.
- `drawWithCache` / `onDrawWithContent` draws the cached halo with a single bilinear `drawImage(..., alpha = g)` and a `2.5.dp` gradient `drawRoundRect` border, with **zero allocations and zero recompositions per frame**.
- Focus scale (`spring(dampingRatio = 0.88f, stiffness = 360f)`), glow fade (`spring(dampingRatio = 0.92f, stiffness = 340f)`), and cushioned scroll (`TvSmoothBringIntoViewSpec` with `22%..78%` viewport centering) are calibrated in phase for 60 Hz (`16.67 ms`).

### 3. Zero Root/Dock Recompositions on D-Pad Move
- Splitting `accentColor` and `previewState` out of `TvLauncherUiState` into dedicated `StateFlow`s guarantees that moving Left/Right in `AppDock` or `AppGrid` **never recomposes `TvLauncherRoot` or the list container**.
- Bidirectional D-Pad `up`/`down` targets are resolved dynamically via lambdas inside `focusProperties`.
- `TvAppRepository.setUiVisible(true)` adopts the `forkyhome-launcher` pattern: skips reloading `PackageManager` on `onStart` if already loaded and no package broadcast occurred.
- **Smart Memory Trim (`MemoryTrimPolicy.kt`):** `TvLauncherApp.onTrimMemory()` never evicts pre-baked VRAM wallpaper or glow caches while Home is visible (`isHomeVisible == true`); it only releases them when backgrounded under memory pressure (`TRIM_MEMORY_BACKGROUND` / `RUNNING_LOW` / `RUNNING_CRITICAL`).

### Verified Live Telemetry (Nokia Streaming Box 8010, `1920×1080 @ 60 Hz`)

Measured via `tools/bench.py` (`dumpsys gfxinfo dev.azagra.tvlauncher framestats`) across an identical 10-second Home (dock + carousel) and Apps (horizontal + vertical) D-Pad burst with ART `speed-profile`:

| Metric (`dev.azagra.tvlauncher`) | Build 13 | Build 14 | Build 15 *(1080p shaders)* | Build 18 *(pre-baked)* | Build 22 *(boot fix)* | Build 25 *(SDF + i18n)* | Build 26 *(`v1.0.0`)* | **`v1.0.1` Build 2 *(zero-bounce)*** | Total Gain (B13 → `v1.0.1`) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---|
| **Frames rendered (10 s)** | — | 260 | 261 | 425 | 420 | 416 | 506 | **509** | **+95%** vs B15 |
| **Janky frames** | 85.96% | 43.85% | 87.36% | 8.00% | 9.05% | 9.18% | 2.63% | **2.63%** *(2.14% hot)* | **32.7× – 40.2× lower** |
| **Missed Vsync** | — | — | 140 | 0 | 0 | 0 | 0 | **0** | **100% eliminated** |
| **Slow bitmap uploads** | — | 2 | 1 | 0 | 0 | 0 | 0 | **0** | **0 uploads** |
| **Total P50 (median)** | 113 ms | 65 ms | 85 ms | 18 ms | 19 ms | 19 ms | 21 ms | **20 ms** | **5.7× faster** |
| **Total P90** | 212 ms | 117 ms | 121 ms | 27 ms | 26 ms | 29 ms | 25 ms | **23 ms** | **9.2× faster** |
| **Total P95** | 267 ms | 129 ms | 133 ms | 32 ms | 32 ms | 38 ms | 34 ms | **26 ms** | **10.3× faster** |
| **Total P99** | 400 ms | 150 ms | 150 ms | 48 ms | 57 ms | 61 ms | 53 ms | **53 ms** *(48 ms hot)* | **7.5× – 8.3× faster** |
| **GPU P50 (median)** | — | — | 50.7 ms | 8 ms | 8 ms | 8 ms | 10 ms | **10 ms** | **5.1× faster** |
| **GPU P90 / P95** | — | — | > 50 ms | 12 / 13 ms | 12 / 13 ms | 12 / 14 ms | 13 / 14 ms | **13 / 14 ms** | **< 16.67 ms** |
| **GPU P99** | — | — | > 50 ms | 15 ms | 14 ms | 16 ms | 15 ms | **15 ms** | **99.8% ≤ 15 ms** |
| **Cold start to focus** | — | — | 299 ms | 297 ms | 329 ms | 422 ms | 310 ms | **306 ms** | `speed-profile` AOT |

> **Note on Total P50 (`20 ms`) vs. GPU P50 (`10 ms`):** Synthetic ADB key injection (`adb shell input keyevent`) adds ~10 ms of input-event timestamp skew (`High input latency`), whereas actual GPU frame execution is **`10 ms` median / `15 ms` P99** (`99.8% ≤ 15 ms`, only `1 / 513` frame at `17 ms`), with **`0` Missed Vsyncs** across 6 consecutive series and **`26.6 MB`** GPU memory (down from `30.35 MB` in `v1.0.0`, well under the `99.53 MB` cap).

---

## Per-App Isolation & Fault Tolerance

- **Parallel Prewarming (`SupervisorJob` + `supervisorScope`):** Jellyfin and all installed/pinned TMDB providers warm in parallel on startup (~10 ms from cache); a down NAS never blocks Prime Video, Disney+, or Netflix.
- **Strict Timeouts & Real Socket Cancellation:**
  - Jellyfin HTTP (`Authorization: MediaBrowser Token="..."`): `connect = 1.5 s`, `read = 2.0 s`, `withTimeoutOrNull(2.5 s)` with `conn.disconnect()` on coroutine cancellation (`flatMapLatest`), plus a **`60 s` RAM negative-cache cooldown** if unreachable.
  - TMDB (`/3/discover/tv` + `/3/discover/movie` in parallel, `w780` backdrops): `connect = 1.8 s`, `read = 2.2 s`, `withTimeoutOrNull(2.6 s)`, plus a **`30 s` RAM negative-cache cooldown** on failure.
  - Android TV 14 `TvProvider` `SecurityException` is isolated in its own `runCatching` and sets `tvProviderDenied = true` once so it never aborts TMDB or spams `logcat`.
- **0–1 ms Synchronous RAM Fast-Path, Thumbnail Prewarm & Cold-Boot Recovery:** `TvLauncherViewModel.onAppFocused()` invokes `TvPreviewRepository.peekCached()` synchronously on the same frame as focus change (`0–1 ms` `appFocused` → `previewSyncHit`, zero `debounce` on cache hit), including `emptyList()` for feedless apps (YouTube, TDT Spain, TV, Spotify, Play Store), proactively prewarms the first 5 Coil carousel thumbnails (`480×270` `RGB_565` `HARDWARE`) in `MemoryCache` to eliminate pop-in, and preserves per-app carousel `LazyListState` across dock switches. On cold device reboot before Wi-Fi/Ethernet connects, `AmbientWallpaperLayer` never caches incomplete/failed bakes; once `NetworkStatusRepository` transitions from `Disconnected` → `Connected`, `TvLauncherViewModel` clears offline cooldowns (`onNetworkRestored()`), increments `imageRetryTick` to retry Coil thumbnails and backdrop baking automatically, and re-runs parallel prewarming with zero remote interaction.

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
