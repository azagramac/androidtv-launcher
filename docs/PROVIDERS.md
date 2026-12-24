# Content Providers Guide (Jellyfin & TMDB — `v1.1.4`)

Starting with **`v1.1.2`**, **Jellyfin supports dual mode**:
1. **Direct Jellyfin API (recommended):** Configure **Server URL + API Key** in **Settings → Content providers → Jellyfin API Key** for instant `< 1 s` loading, crisp `16:9` cards, and zero CPU overhead on the TV box.
2. **Native Android TV fallback (zero config):** If URL or API key are left empty, the launcher automatically reads Jellyfin through Android TV's native `TvProvider` (`READ_TV_LISTINGS`), controlled inside the Jellyfin TV app.

**TMDB** remains optional and recommended for streaming platforms (**Prime Video**, **Disney+**, **Netflix**, **Max**, **Apple TV+**, **SkyShowtime**) to unlock clean 16:9 backdrops and automatic 10-second wallpaper rotation.

> [!TIP]
> When entering keys on TV, open the **Google TV** app on your phone (or Android TV Remote), tap the **keyboard icon**, and paste directly into the dialog.

---

## 1. Jellyfin

### Option A: Direct Jellyfin Server API (Recommended — `v1.1.2`)
1. In Jellyfin Web, go to **Dashboard → API Keys** and create a key.
2. On your TV, go to **Settings → Content providers → Jellyfin API Key**.
3. Enter:
   - **Server URL:** HTTP or HTTPS address. If no scheme is given, `http://` is assumed; if no port is given, port **`8096`** is used automatically. If you specify a port after the host/IP, that port takes priority.
   - **API Key / Token:** The key created in Jellyfin (the first user is auto-detected).
4. Press **Save**.
5. **Offline safety:** If the Jellyfin server is unreachable, requests time out cleanly (`2 s` connect / `2.5 s` read / `3 s` total) with a `60 s` RAM cooldown fallback to `AmbientBrandOnly` — never blocking the launcher or spiking CPU.

### Option B: Native Android TV Integration (Fallback when unconfigured)
If you leave **Server URL** and **API Key** empty, no token is needed:

### How it works
1. Grant the launcher Android TV's listings permission (requested automatically on first launch, or via ADB):
   ```bash
   adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
   ```
2. Inside the **Jellyfin Android TV** app, enable its home-screen channel / recommendations (*Settings → Integration / Home screen*).
3. **Android TV Launcher** reads Jellyfin's `WatchNext` and `PreviewPrograms` entries natively and:
   - Displays the **"Recently added in Jellyfin"** carousel and the tilted diagonal poster collage (`-14°`).
   - Prioritizes **movies (`TYPE_MOVIE`)** ahead of **series, seasons, and episodes** (`TYPE_TV_SERIES`, `TYPE_TV_SEASON`, `TYPE_TV_EPISODE`).
   - Preserves Jellyfin's `/Items/Latest` insertion order (**ascending `_ID`**, so the newest added movies appear first).
   - Keeps `WatchNext` entries with active playback progress (`playbackProgress != null`) and filters out unrelated types (such as music albums).
   - Preserves the RAM cache when returning from other apps and applies a **`750 ms` debounced silent diff** on `ContentObserver` updates (zero flicker).

### Known Issue: `org.jellyfin.androidtv 0.20.2` (`versionCode 200299`) + Music Library
When a **Music** library is included in a user's Jellyfin home-screen preferences, **`org.jellyfin.androidtv 0.20.2`** publishes the exact same 50 music albums across all three preview channels (`Últimos contenidos`, `Películas`, and `Nuevos episodios`) with `COLUMN_TYPE = 6` (`TYPE_CHANNEL`):
- **Symptom in the launcher:** Only **4 series episodes** from `Siguiente` (`WatchNext` / `TYPE_TV_EPISODE`) appear, **0 movies** are shown, and `TvLauncherDiag` reports:
  ```text
  jellyfinScan | pkg=org.jellyfin.androidtv raw=157 watchNext=4 movies=0 series=8 types=6:153 final=4
  ```
- **Fix (in Jellyfin Web, no launcher changes needed):**
  1. Open `http://<JELLYFIN_HOST>:8096/web/#/mypreferenceshome` (or **`≡` → Settings → Home**).
  2. Locate the **Music** (`Música`) library and **uncheck** it from home-screen sections / latest media (keep **Movies** and **Shows** checked).
  3. Click **Save**.
  4. Force-close and reopen **Jellyfin** on the TV so `LeanbackChannelWorker` re-runs and refreshes `TvProvider`.
- **Verified result on Nokia Streaming Box 8010 (`org.jellyfin.androidtv 0.20.2`):**
  ```text
  jellyfinScan | pkg=org.jellyfin.androidtv raw=111 watchNext=4 movies=96 series=17 types=6:2 final=12
  ```
  All **12 cards** populate immediately with the newest added movies first (and `types=6:2` leaves only the `Movies` and `Shows` library shortcuts in *My Media*).

> [!NOTE]
> If Jellyfin publishes no rows or the NAS is offline, the launcher falls back cleanly to the soft brand wallpaper (`AmbientBrandOnly`) without affecting Prime Video, Disney+, or any other app.

---

## 2. TMDB API (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime)

On Android TV 14, third-party apps often embed promotional badges (*"New movie"*, *"Top 10"*) inside their `TvProvider` thumbnails. When a **TMDB API key** is configured, **TMDB takes priority over `TvProvider`** for supported streaming apps so you get:
- Clean, text-free 16:9 backdrops at adaptive resolution: **`w1280` → `1280×720` `ARGB_8888` `HARDWARE`** on HD/FHD/QHD surfaces and **`original` → `1920×1080` `ARGB_8888` `HARDWARE`** on real 4K surfaces (zero dark-scrim banding; carousel cards stay `w780` → `396×224` `RGB_565` `HARDWARE`).
- Automatic **10-second static backdrop rotation** with anticipated background preloading and a **`1200 ms` `FastOutSlowInEasing` alpha-only crossfade** (manual D-Pad navigation switches immediately with zero queued transitions).
- Spanish (`es-ES` / `ES`) trending & new-release carousels.

### How to get a free TMDB API Key
1. Create a free account (or sign in) at [themoviedb.org](https://www.themoviedb.org/).
2. Go to **Profile → Settings → API** ([themoviedb.org/settings/api](https://www.themoviedb.org/settings/api)).
3. Request a **Developer** API key (personal / non-commercial use is free).
4. Copy either:
   - **API Key (v3 auth)** (short 32-character hex key), **or**
   - **API Read Access Token (v4 auth)** (long JWT Bearer token).
   Both formats are auto-detected by the launcher.

### How to enter it in the launcher
1. On your TV, go to **Settings → Content providers → TMDB API Key**.
2. Paste your v3 API Key or v4 Read Access Token and press **DPAD_DOWN → Save**.
3. *(Optional for self-builds)*: if the APK was compiled with `TMDB_API_KEY` in `local.properties` or GitHub Secrets, the drawer shows **Built-in** and works automatically without entering a key. Leaving the field empty falls back to the built-in key.

---

## 3. Backup & Portability

Settings (pinned apps, card style, theme mode, preview toggles, and TMDB API key) are stored locally in Jetpack DataStore and included when you use **Settings → Export / Import**:
```text
Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json
```

---

## 4. Automatic ART `speed-profile` Optimization

Every release APK bundles an expanded `assets/dexopt/baseline.prof` covering `dev.azagra.tvlauncher/**` and hot Jetpack Compose / Material 3 / Coil paths via `androidx.profileinstaller`.
- **Automatic (zero user action):** On first launch or OTA update, `ProfileInstaller` installs the profile. During the first idle cycle while plugged in (`bg-dexopt-job`), Android 14 automatically compiles the app to **`speed-profile`**.
- **Cannot be forced from inside the app:** Android restricts `cmd package compile` to `shell`/`root`.
- **Optional instant compilation (ADB, testing only):**
  ```bash
  adb -s <TV_BOX_IP>:5555 shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher
  ```
