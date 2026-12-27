# Architecture & Performance Reference (`v1.1.5`)

Technical documentation for **Android TV Launcher** (`dev.azagra.tvlauncher`), engineered for **60 Hz / 60 FPS (< 16.67 ms/frame)** operation on Android TV 14+ devices — profiled and tuned on the **Nokia Streaming Box 8010** (Amlogic S905X4-K, Mali-G31 MP2, 4 GB RAM, `1920×1080 @ 60.00 Hz`).

---

## Build Stack & SDK Targets

| Component | Version / Value |
|---|---|
| `applicationId` / `namespace` | `dev.azagra.tvlauncher` |
| `minSdk` / `targetSdk` / `compileSdk` | `34` / `34` / `37.1` |
| Gradle / AGP / Kotlin | `9.8.2` / `9.5.3` / `2.5.0` |
| Compose BOM | `2026.12.00` |
| Material 3 / Compose for TV | `1.5.0` (Expressive) / `1.1.0` |
| Image Loading | Coil 3 (`3.7.0`, OkHttp fetcher, RAM-only cache) |
| Persistence | Jetpack DataStore Preferences (`1.3.0`) + flat `filesDir/.version` (OTA state) |
| TV Channels | `androidx.tvprovider` (`1.1.0`) — native Jellyfin integration |
| Dynamic Color | `androidx.palette` (`1.1.0`) |
| Startup & AOT | `androidx.profileinstaller` (`1.4.1`) + expanded `app/src/main/baseline-prof.txt` |
| Supported ABIs | `arm64-v8a`, `armeabi-v7a` |

---

## Layered Architecture

The app uses manual dependency injection (`TvLauncherContainer`) for minimal cold-start latency (`~285–306 ms` to window focus). All repositories operate strictly on `ApplicationContext`.

```text
TvLauncherApp (Manual DI + Coil 3 RAM-Only SingletonImageLoader)
 └─ TvLauncherContainer
     ├─ TvAppRepository          PackageManager (IO, load-once + ACTION_PACKAGE_* receiver) + LruCache (icon/banner/accent pair)
     ├─ TvPreviewRepository      TMDB-first for streaming apps -> native TvProvider (Jellyfin movies > series/episodes, silent diff) -> RAM LruCache
     │   └─ TmdbCatalogRepository  Parallel /discover/tv + /discover/movie (watch_region=ES, es-ES; w780 cards, w1280/original wallpapers)
     ├─ NetworkStatusRepository  Shared StateFlow: Default + NOT_VPN Physical + clearCapabilities() TRANSPORT_VPN + tun*/wg* fallback
     ├─ SystemClockRepository    BroadcastReceiver (TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED) + SolarSchedule (Auto Dark/Light)
     ├─ TvSettingsStore          DataStore Preferences (no-op guarded writes)
     └─ OtaUpdateRepository      GitHub Releases OTA (once/boot +5 min + manual About check, .version flat state, FileProvider)
          │
          ▼
TvLauncherViewModel
 ├─ state: StateFlow<TvLauncherUiState>        (Structural state: tab, apps, pinned, settings, clock, network)
 ├─ accentColor: StateFlow<Int>                (Hot focus state -> AmbientWallpaperLayer, TopBarSection, ContextualContentRow)
 ├─ previewState: StateFlow<PreviewUiState>    (Hot preview state -> AmbientWallpaperLayer, ContextualContentRow)
 ├─ isForegroundState: StateFlow<Boolean>      (Isolated -> only AmbientWallpaperLayer rotation lifecycle)
 └─ otaDialogState: StateFlow<OtaDialogUiState?> (Isolated -> only OtaDialogHost)
          │
          ▼
TvLauncherRoot (3-Layer Compose TV UI)
 ├─ Layer 1: AmbientWallpaperLayer  (Adaptive 1280×720 / 1920×1080 ARGB_8888 -> HARDWARE, 24 MiB LRU, double-buffered 1200 ms TMDB crossfade)
 ├─ Layer 2: TopBar + ContextualContentRow (Fixed-height 16:9 carousel, positional LazyRow slot reuse, lightweight Box cards)
 ├─ Layer 3: AppDock / AppGrid      (Lightweight Box + combinedClickable, lazy off-UI 96×64 HARDWARE SDF glow)
 └─ Overlay: OtaDialogHost          (Material 3 Expressive modal, LinearWavyProgressIndicator)
```

---

## Key `v1.1.4` / `v1.1.2` Engineering Changes

### 1. Dual-Mode Jellyfin Integration (`TvPreviewRepository.kt`)
- **Direct API (recommended when configured):** When `jellyfinUrl` and `jellyfinApiKey` are set in **Settings → Content providers → Jellyfin server**, `TvPreviewRepository` queries `/Users/{id}/Items/Latest` directly over HTTP/HTTPS (`normalizeJellyfinBaseUrl` defaults to `http://` and port **`8096`** when omitted, preserving any explicit port).
- **Resilience & zero CPU spikes:** Strict timeouts (`2 s` connect / `2.5 s` read / `3 s` total), cancellable `HttpURLConnection`, and a `60 s` RAM negative-cache cooldown (`AmbientBrandOnly`) if the server is offline — never blocks the UI and never falls back to `org.jellyfin.androidtv`'s slow `ImageProvider` (`277–360 %` CPU).
- **Pre-resized HTTP images:** Carousel cards use `Backdrop?maxWidth=480&quality=80` (with `Primary` fallback); the `-14°` diagonal collage uses `Primary?maxWidth=240&quality=75`, loading in **`~0.5–1.5 s`** from cold start instead of `10–15 s`.
- **Native `TvProvider` fallback (when unconfigured):** Reads `WatchNextPrograms` and `PreviewPrograms` natively via `READ_TV_LISTINGS` with silent `ContentObserver` diff on launcher resume (`setUiVisible(true)` → `scheduleDebouncedInvalidation()`).
- **No Jellyfin API key or server URL:** Reads `WatchNextPrograms` and `PreviewPrograms` natively via `READ_TV_LISTINGS`.
- **Priority & filtering (`sortJellyfinCandidates`):** Allows `TYPE_MOVIE` and `JELLYFIN_SERIES_TYPES` (`TYPE_TV_SERIES`, `TYPE_TV_SEASON`, `TYPE_TV_EPISODE`). Movies always rank ahead of series/episodes; `WatchNext` series/episodes without active playback progress are discarded; non-media types (e.g. music albums, type `6`) are excluded and logged under `jellyfinScan`.
- **Newest-first ordering (`_ID` ascending):** `LeanbackChannelWorker` inserts `/Items/Latest` via `bulkInsert` with the newest item first (lowest `_ID`). `sortJellyfinCandidates` ties by **`.thenBy { it.id }`** (matching `queryPreview`) so the 12 cards always show the most recently added movies first.
- **Known `org.jellyfin.androidtv 0.20.2` quirk:** If a **Music** library is enabled in Jellyfin Home preferences, `0.20.2` populates `latest_media`, `latest_movies`, and `latest_episodes` with 50 duplicate music albums (`type = 6`, `TYPE_CHANNEL`), leaving only `Siguiente` episodes. See [PROVIDERS.md](PROVIDERS.md#known-issue-orgjellyfinandroidtv-0202-versioncode-200299--music-library).
- **Zero flicker on app return:** Removed `cache.evictAll()` from `setUiVisible(true)`. `ContentObserver` uses a `750 ms` debounce and runs a silent diff on `Dispatchers.IO` (`samePreviewList`, comparing semantic fields without volatile `_ID`), emitting invalidations only when data actually changes.
- **Clean backdrops only:** `TvProvider` thumbnails/posters are never used as `backdropUrl` (preventing stretched promotional text badges). For streaming apps with a configured TMDB key, **TMDB takes priority over `TvProvider`**.

### 2. Adaptive HD/4K Ambient Wallpapers & Double-Buffered `1200 ms` Crossfade (`AmbientWallpaperLayer.kt` & `TmdbCatalogRepository.kt` — `v1.1.4`)
- **Surface-aware resolution (`resolveWallpaperProfile`):** Reads real Compose container pixels (`LocalWindowInfo.current.containerSize`, never physical panel resolution) to pick **`1280×720`** (`TMDB w1280`) for HD/FHD/QHD and **`1920×1080`** (`TMDB original`) for real 4K (`2160p+`) surfaces, preserving exact window aspect ratio. Carousel cards stay completely untouched (`396×224`, `RGB_565`, `HARDWARE`).
- **`ARGB_8888` baking + `HARDWARE` texture:** Eliminates dark-scrim color banding introduced by `RGB_565`, marks the baked bitmap opaque (`setHasAlpha(false)`), and copies it to `Bitmap.Config.HARDWARE` (A/B tested on Mali-G31 MP2: keeping software `ARGB_8888` doubled GPU memory to `65.30 MB` with zero GPU-time improvement, while `RGB_565 HARDWARE` promoted internally to `RGBA_8888` with identical VRAM).
- **Byte-budgeted RAM-only cache (`24 MiB`):** `bakedWallpaperCache` tracks exact pixel bytes (`width * height * 4`), never uses disk cache (`0` extra NAND writes), and sets `CachePolicy.DISABLED` on intermediate software Coil requests (`loadSoftwareBitmap`) so raw decoded backdrops are never duplicated in Coil's `MemoryCache`.
- **Double buffer (`baseBitmap` / `nextBitmap`) & `1200 ms` crossfade:** Only TMDB catalogs (`isTmdbCatalog == true` with `≥ 2` backdrops) rotate automatically every **`10 s`**, preloading the next wallpaper on `Dispatchers.IO` after `3 s` of D-Pad idle and crossfading alpha-only for **`1200 ms`** (`FastOutSlowInEasing`, `60 FPS`, `0` missed Vsync, `2.70%` jank).
- **Zero-overhead manual D-Pad navigation:** Cache hits update a plain draw holder synchronously in the same frame (zero extra recompositions, zero coroutine allocations, no crossfade or queued transitions). Rotation cancels immediately on `isForeground == false` (`0` frames rendered in background) or any D-Pad input.

### 3. Lightweight Cards & Lazy Off-UI Halo Baking (`ContextualContentRow.kt` & `AppRow.kt`)
- **`ContextualContentRow.kt`:** Switched `LazyRow` from package-prefixed keys to **positional keys** (`{ index, _ -> index }`) so switching apps reuses the 5 mounted slots in-place instead of destroying and recreating 5 `RenderNode` trees (~28–35 ms `draw` → **`0.4–4.9 ms`**). Replaced `androidx.tv.material3.Surface` with a lightweight `Box` + `drawWithCache`. Thumbnails decode at exact 1:1 1080p density (`396×224`).
- **`AppRow.kt`:** Replaced `androidx.tv.material3.Surface` in `AppDockCard` with `Box` + `combinedClickable`. Pre-baked `96×64` SDF halos (`cardGlowCache`) are looked up O(1) via `peekCardGlow` and baked lazily on `Dispatchers.Default` only when a card becomes active (`isFocused || isMoving`).

### 4. Material 3 Expressive OTA Updater (`OtaUpdateRepository.kt` & `OtaUpdateDialog.kt`)
- **Zero cold-start impact:** Runs after `firstFrameReady` + a `20 s` post-launch quiet window, waiting until `SystemClock.elapsedRealtime() >= 5 min` once per boot (`@Volatile checkedThisBoot`).
- **Branch-aware & downgrade-safe (`OtaReleaseSelector`):** Stable builds check `/releases/latest`; pre-release builds check `/releases?per_page=10` and show **Update to stable** only when `stableVersionCode >= installedVersionCode` (preventing `INSTALL_FAILED_VERSION_DOWNGRADE`).
- **Flat `.version` state file (`filesDir/.version`):** Stores `installed_version`, `checked_at_ms`, `update_available`, `remote_version`, `dismissed`, `dismissed_at_ms`. Suppresses the dialog for 48 hours for the same `installed_version` + `remote_version` and writes atomically **only when a meaningful field changes** (never just for `checked_at_ms`).
- **Safe Android TV 14 install & cancel recovery:** Checks `canRequestPackageInstalls()` (`ACTION_MANAGE_UNKNOWN_APP_SOURCES` guarded with `resolveActivity`, falling back to `ACTION_APPLICATION_DETAILS_SETTINGS`). On return to foreground (`setForeground(true)`), any `Installing` phase resets back to `Prompt` so cancelling the system installer never traps the user; `Back` also works outside `Downloading`. Residual `.apk` files in `cacheDir/ota_updates/` are purged automatically on the next startup after the first frame.
- **Compact 1080p/4K UI:** `fillMaxWidth(0.64f)` (`520..610.dp`), `RoundedCornerShape(28.dp)`, dual-layer pastel organic blob, official `ic_launcher_ota`, channel badge pill, clean localized summary, and **`LinearWavyProgressIndicator`** for download (determinate) and install (indeterminate).

---

## Verified Live Telemetry (Nokia Streaming Box 8010, `1920×1080 @ 60 Hz`)

Measured via [`tools/bench.py`](../tools/bench.py) (`--series 3 --settle 5`, `dumpsys gfxinfo framestats`) under real ART **`speed-profile`**:

| Metric (`dev.azagra.tvlauncher`) | `v1.0.1` B2 | `v1.1.1` | `v1.1.2` | `v1.1.3` | **`v1.1.4`** *(TMDB `w1280`)* | Target |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Cold start** (`onWindowFocusChanged`) | 306 ms | 294 ms | 375 ms | 334 ms | **348 ms** | Fast boot |
| **Frames redrawn (burst)** | 509 | 558 | 479 | 483 | **503** | Smooth 60 Hz |
| **Janky frames** | 2.63% | 3.76% | 3.34% | 2.78% | **4.15%** *(S1/S2/S3: 4.15 / 3.97 / 4.37%)* | < 5.0% |
| **Missed Vsync** | 0 | 0 | 0 | 0 | **0** ✅ | 0 |
| **Slow bitmap uploads** | 0 | 0 | 0 | 0 | **0** ✅ | 0 |
| **`slow_ui_thread`** | — | 12 | 11 | 7 | **14** *(17 / 12 / 14)* | — |
| **`slow_issue_draw`** | — | 15 | 8 | 8 | **15** *(17 / 11 / 15)* | — |
| **Total P50 / P90 / P95 / P99** | 20/23/26/53 | 20/29/34/73 | 19/29/34/57 | 20/28/32/48 | **20 / 29 / 34 / 61 ms** ✅ | — |
| **GPU P50 / P90 / P95 / P99** | 10/13/14/15 | 10/13/13/16 | 9/12/13/13 | 10/13/13/14 | **10 / 13 / 13 / 14 ms** ✅ *(all 3 series)* | ≤ 16.67 ms |
| **GPU Memory** | 26.60 MB | 20.08 MB | 23.86 MB | 23.53 MB | **31.66 MB** *(24.63–35.19 MB)* | Stable VRAM |
| **Idle CPU / Extra NAND writes** | 0.0% / 0 | 0.0% / 0 | 0.0% / 0 | 0.0% / 0 | **0.0% / 0** ✅ | 0.0% / 0 |
| **Cached preview latency** | 0–1 ms | 0–1 ms | 0–1 ms | 0–1 ms | **0–1 ms** ✅ | 0–1 ms |

> **Note on `Frames redrawn (burst)`:** This counter is **not FPS** — Android Compose only renders frames when UI pixels change. `v1.1.4` preserves **`GPU P95 = 13 ms / P99 = 14 ms`** across all 3 consecutive series with `1280×720 ARGB_8888` TMDB backdrops active, and executes the `1200 ms` automatic crossfade at **`60 FPS`** (`74` frames, `0` Missed Vsync, `2.70%` jank).
>
> **Note on Lint (`v1.1.4`):** Removed redundant legacy `mipmap-{mdpi..xxxhdpi}` PNGs, `mipmap-anydpi-v26`, and unused `drawable/ic_launcher_vector.xml`, reducing `lintRelease` from `27` warnings to **`6` informational warnings (`0` errors)**.

### How to Reproduce the Benchmarks

1. **Connect via ADB** and ensure the device has settled after boot (avoid background CPU spikes such as Jellyfin's `ImageProvider` indexing):
   ```bash
   adb connect <TV_BOX_IP>:5555
   adb -s <TV_BOX_IP>:5555 shell top -n 1 -b | head -n 12
   ```
2. **Verify `speed-profile`** (right after `adb install -r`, ART resets to `verify`; Android 14 compiles automatically on idle, or you can trigger it for testing with `--compile`):
   ```bash
   adb -s <TV_BOX_IP>:5555 shell "dumpsys package dev.azagra.tvlauncher | grep -A 4 'Dexopt state'"
   ```
3. **Run the 3-series D-Pad burst benchmark** (5 s settle between runs so previous animations/IO never contaminate the next burst):
   ```bash
   python3 tools/bench.py --serial <TV_BOX_IP>:5555 --series 3 --settle 5 --out bench-v1.1.4.json
   # Add --compile right after an adb install -r if Dexopt shows `verify`:
   python3 tools/bench.py --serial <TV_BOX_IP>:5555 --compile --series 3 --settle 5 --out bench-v1.1.4.json
   ```
4. **Compare two runs side-by-side:**
   ```bash
   python3 tools/bench.py --compare bench-base.json bench-v1.1.4.json
   ```
5. **Verify `0.0 %` idle CPU** (on Home with no D-Pad input):
   ```bash
   adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher reset >/dev/null
   sleep 8
   adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher | grep -E "Total frames rendered|Janky frames"
   adb -s <TV_BOX_IP>:5555 shell top -H -n 1 -b -p "$(adb -s <TV_BOX_IP>:5555 shell pidof dev.azagra.tvlauncher | tr -d '\r')" | head -n 12
   ```

---

## NAND Flash Preservation & Supported Locales

1. **Coil 3 RAM-Only Cache:** `.diskCache { null }` + `CachePolicy.DISABLED`; 25% heap RAM cache.
2. **Flat `.version` OTA state:** Written atomically only when `installed_version`, `update_available`, `remote_version`, or `dismissed` changes.
3. **No-Op Write Guards:** `TvSettingsStore` and `TvBackupManager` skip redundant disk writes; per-key `[KEY]` logs in `TvDiagLog` are gated behind `Log.isLoggable(TAG, Log.VERBOSE)`.
4. **Supported Locales:** `en` (default), `es`, `es-rES`, `fr`, `de`, `pt`, `it`, `zh`, `ja` (85/85 strings translated across all 8 locales).
