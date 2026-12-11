# ADB Deployment, Profiling & Revert Guide (Android TV 14)

Complete reference for installing **Android TV Launcher** via ADB, setting it as the default Home screen (replacing `com.google.android.tvlauncher`), configuring Jellyfin/TMDB, compiling ART `speed-profile`, benchmarking 60 FPS with `dumpsys gfxinfo`, and reverting to the stock launcher at any time.

- **Package:** `dev.azagra.tvlauncher`
- **Home Activity:** `dev.azagra.tvlauncher/.MainActivity`
- **Stock Default Launcher:** `com.google.android.tvlauncher`

---

## 1. Enable ADB Debugging on the TV Box

1. Go to **Settings → Device Preferences → About**.
2. Click **Build** 7 times until Developer Options are enabled.
3. Go to **Settings → Device Preferences → Developer options** and enable **USB / Network debugging**.

## 2. Connect via ADB

```bash
adb connect <TV_BOX_IP>:5555
adb devices
```

## 3. Install the APK

Download the signed APK from [GitHub Releases](https://github.com/azagramac/androidtv-launcher/releases/latest) (or build locally) and install it:

```bash
adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.0.0-release.apk
```

*(If installing a local build: `adb -s <TV_BOX_IP>:5555 install -r app/build/outputs/apk/release/AndroidTvLauncher-release.apk`.)*

## 4. Grant TV Channel Preview Permission

```bash
adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
```

*(Note: `com.android.providers.tv.permission.READ_EPG_DATA` is an install-time permission declared in `AndroidManifest.xml` and cannot be changed with `pm grant`.)*

> [!NOTE]
> On Android TV 14 (such as the Nokia Streaming Box 8010), `TvProvider` queries (`watch_next_program` / `preview_program`) are restricted to system-signed launchers (`ACCESS_ALL_EPG_DATA`). **Android TV Launcher** handles this automatically by isolating `TvProvider` and using its modular **Jellyfin REST API** and **TMDB Streaming Catalog** providers, falling back cleanly to each app's soft full-screen brand wallpaper (`AmbientBrandOnly`) for apps without feeds.

## 5. Set as Default Launcher

Verify the current Home activity (expected: `com.google.android.tvlauncher/.MainActivity`):

```bash
adb -s <TV_BOX_IP>:5555 shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME
```

Set **Android TV Launcher** as the default Home activity and press Home:

```bash
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

If pressing **Home** on the remote still opens the stock launcher, disable `com.google.android.tvlauncher` for user `0`:

```bash
adb -s <TV_BOX_IP>:5555 shell pm disable-user --user 0 com.google.android.tvlauncher
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

## 6. ART Baseline Profile (`speed-profile`)

Every release APK bundles `assets/dexopt/baseline.prof` via `androidx.profileinstaller`. Android 14 automatically compiles the app to **`speed-profile`** during the first idle cycle (since a TV box stays plugged into AC power).

To force immediate AOT compilation right after sideloading (optional, useful before benchmarking):

```bash
adb -s <TV_BOX_IP>:5555 shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher
adb -s <TV_BOX_IP>:5555 shell "dumpsys package dev.azagra.tvlauncher | grep -A 5 'Dexopt state'"
```

Expected output: `arm: [status=speed-profile] [reason=cmdline] [primary-abi]`.

## 7. Configure Jellyfin & TMDB

Configure **Jellyfin** and **TMDB** directly from **Settings → Content providers** on the TV (see [**`docs/PROVIDERS.md`**](PROVIDERS.md) for step-by-step instructions on obtaining your API keys).

Alternatively, you can also restore a `tv_launcher_backup.json` file via **Settings → Import**:

```json
{
  "app": "dev.azagra.tvlauncher",
  "version": 1,
  "iconStyle": "ROUNDED_22",
  "showContentPreview": true,
  "showNonTvApps": false,
  "pinned": ["com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.tv.tdtspain", "org.jellyfin.androidtv"],
  "jellyfinUrl": "http://<NAS_IP>:8096",
  "jellyfinApiKey": "<JELLYFIN_API_KEY>",
  "tmdbApiKey": "<OPTIONAL_TMDB_KEY_OR_BEARER>"
}
```

Push to device:

```bash
adb -s <TV_BOX_IP>:5555 push tv_launcher_backup.json /sdcard/Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json
```

---

## 🔍 Diagnostics & 60 FPS Profiling

### Structured Logcat (`TvLauncherDiag`)
```bash
adb -s <TV_BOX_IP>:5555 logcat -c
adb -s <TV_BOX_IP>:5555 logcat -v time -s TvLauncherDiag:I AndroidRuntime:E
```

### Live Frame-Time Benchmark (`dumpsys gfxinfo` & `tools/bench.py`)
Run the automated A/B benchmark script (zero external Python dependencies):
```bash
python3 tools/bench.py --serial <TV_BOX_IP>:5555 --compile --series 3 --out bench-current.json
python3 tools/bench.py --compare bench-base.json bench-current.json
```

Or manually via ADB:
```bash
adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher reset
# Navigate Home (dock + carousel) and Apps (horizontal + vertical) with the remote
adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher framestats
```

### Live Screenshot Capture
```bash
adb -s <TV_BOX_IP>:5555 exec-out screencap -p > screenshot.png
```

---

## ↩️ Revert to Stock Launcher (`com.google.android.tvlauncher`)

Run these commands to restore the original Android TV launcher at any time:

```bash
adb -s <TV_BOX_IP>:5555 shell pm enable com.google.android.tvlauncher
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

To also uninstall **Android TV Launcher** (optional):

```bash
adb -s <TV_BOX_IP>:5555 uninstall dev.azagra.tvlauncher
```

---

## 🎮 Remote Control Reference

- **`OK` / `DPAD_CENTER`** on a dock app: Launches the app directly.
- **`DPAD_UP`** from the dock: Moves focus into the contextual content carousel (or directly to the Top Bar if the app has no feed); **`DPAD_DOWN`** returns to the exact previously focused app in the dock.
- **Long-press `OK`** or **`Menu`** on any app card: Move · Open · Pin/Unpin · App Info · Uninstall.
- **Move Mode (`Left`/`Right`):** Reorders apps directly in the Home dock; press `OK` or `Back` to finish.
- **`Back`** or **`Home`**: Returns to **Home** and resets dock focus to the first app without closing the launcher.
