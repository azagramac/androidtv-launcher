# Architecture & Performance Reference (`v1.1.3`)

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
     │   └─ TmdbCatalogRepository  Parallel /discover/tv + /discover/movie (watch_region=ES, es-ES, clean 16:9 w780 backdrops)
     ├─ NetworkStatusRepository  Default NetworkCallback (Ethernet / Wi-Fi RSSI) + TRANSPORT_VPN callback (WireGuard)
     ├─ SystemClockRepository    BroadcastReceiver (TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED) + SolarSchedule (Auto Dark/Light)
     ├─ TvSettingsStore          DataStore Preferences (no-op guarded writes)
     └─ OtaUpdateRepository      GitHub Releases OTA (once/boot +5 min, .version flat state, FileProvider + safe TV 14 install)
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
 ├─ Layer 1: AmbientWallpaperLayer  (Static pre-baked 640×360 RGB_565 -> HARDWARE blit; 10 s rotation TMDB-only)
 ├─ Layer 2: TopBar + ContextualContentRow (Fixed-height 16:9 carousel, positional LazyRow slot reuse, lightweight Box cards)
 ├─ Layer 3: AppDock / AppGrid      (Lightweight Box + combinedClickable, lazy off-UI 96×64 HARDWARE SDF glow)
 └─ Overlay: OtaDialogHost          (Material 3 Expressive modal, LinearWavyProgressIndicator)
```

---

## Key `v1.1.2` Engineering Changes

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

### 2. Static Idle Wallpapers & Exclusive 10 s TMDB Rotation (`AmbientWallpaperLayer.kt`)
- Removed the continuous `withFrameNanos` Ken Burns loop so the screen stays **100% static at rest** (`0.0 %` CPU in `top -H`).
- Wallpaper baking runs on `Dispatchers.Default` at **`640×360` `RGB_565` → `HARDWARE`** (`-55%` texture bandwidth on Mali-G31 vs `960×540`), cached in `LruCache(12)`.
- Intermediate software poster/backdrop loads use an isolated **`memoryCacheKey("sw|$w|$h|$url")`** so they never overwrite `396×224` `HARDWARE` card thumbnails in Coil's `MemoryCache`. Jellyfin's diagonal collage fetches **`6` unique posters in batches of `2`** to avoid saturating `ImageProvider`.
- Manual D-Pad switches render in a **single opaque pass** (no double-blit alpha overhead).
- Only TMDB catalogs (`isTmdbCatalog == true` with `≥ 2` clean `backdropUrl`s) rotate automatically every **`10 s`** with a **`500 ms` `FastOutSlowInEasing` crossfade**, resetting on any `InputActivity.lastKeyUptimeMs` update and stopping immediately when hidden or outside Home.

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

| Metric (`dev.azagra.tvlauncher`) | `v1.0.1` B2 | `v1.1.0-testing.13` | `v1.1.1` *(R2 / R3)* | **`v1.1.2` *(R2 / R3)*** | Target |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Cold start** (`onWindowFocusChanged`) | 306 ms | 287 ms | 294 ms | **375 ms** | Fast boot |
| **Frames redrawn (burst)** | 509 | 595 | 558 / 546 | **467 / 479** *(fewer redraws)* | Lower = less work |
| **Janky frames** | 2.63% | 6.61% | 3.76% / 4.58% | **3.64% / 3.34%** ✅ | < 5.0% |
| **Missed Vsync** | 0 | 2 | 0 / 1 | **0 / 0** ✅ | 0 |
| **Slow bitmap uploads** | 0 | 1 | 0 / 0 | **0 / 0** ✅ | 0 |
| **`slow_ui_thread`** | — | 28 | 12 / 18 | **11 / 11** ✅ | — |
| **`slow_issue_draw`** | — | 30 | 15 / 21 | **10 / 8** ✅ | — |
| **Total P50 / P90 / P95 / P99** | 20/23/26/53 | 23/36/53/109 | 20/29/34/73 / 20/28/32/69 | **20/28/31/61 / 19/29/34/57 ms** ✅ | — |
| **GPU P50 / P90 / P95 / P99** | 10/13/14/15 | 11/14/15/4950 | 10/13/13/16 / 11/13/13/14 | **10/12/13/13 / 9/12/13/13 ms** ✅ | ≤ 16.67 ms |
| **GPU Memory** | 26.60 MB | 21.39 MB | 20.08 / 20.08 MB | **23.86 / 24.01 MB** | Low VRAM |
| **Cached preview latency** | 0–1 ms | 0–1 ms | 0–1 ms | **0–1 ms** ✅ | 0–1 ms |

> **Note on `Frames redrawn (burst)`:** This counter is **not FPS** — Android Compose only renders frames when UI pixels change. Fewer redrawn frames with **`0` Missed Vsync**, **`0` Slow uploads**, **`3.34%` jank**, and **`GPU P99 = 13 ms`** indicates fewer redundant redraws and steadier 60 FPS pacing.
>
> **Note on the `4950 ms` GPU bucket:** In Android `dumpsys gfxinfo`, `4950 ms` is the histogram overflow bucket (`> 25 ms`), not an actual 4.95 s stall. With the isolated `sw|...` Coil cache key and bounded Jellyfin collage fetch, `v1.1.1` eliminates the `4950 ms` bucket across all 3 series (`GPU P99 = 16 ms` in R2, `14 ms` in R3).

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
   python3 tools/bench.py --serial <TV_BOX_IP>:5555 --series 3 --settle 5 --out bench-v1.1.1.json
   # Add --compile right after an adb install -r if Dexopt shows `verify`:
   python3 tools/bench.py --serial <TV_BOX_IP>:5555 --compile --series 3 --settle 5 --out bench-v1.1.1.json
   ```
4. **Compare two runs side-by-side:**
   ```bash
   python3 tools/bench.py --compare bench-base.json bench-v1.1.1.json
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
4. **Supported Locales:** `en` (default), `es`, `es-rES`, `fr`, `de`, `pt`, `it`, `zh`, `ja` (73/73 strings translated across all 8 locales).
