# Installation, ADB Deployment, OTA Testing & Revert Guide (Android TV 14)

Complete reference for installing **Android TV Launcher** on a brand-new TV box (**with or without ADB**), setting it as the default Home screen (replacing `com.google.android.tvlauncher`), configuring providers, verifying the built-in OTA updater, benchmarking 60 FPS with `dumpsys gfxinfo`, and reverting to the stock launcher at any time.

- **Package:** `dev.azagra.tvlauncher`
- **Home Activity:** `dev.azagra.tvlauncher/.MainActivity`
- **Stock Default Launcher:** `com.google.android.tvlauncher`

---

## 0. First-Time Install via `.apk` (No ADB Required)

If you are installing the APK for the first time directly on your Android TV 14+ device:

1. **Download & install** the signed `.apk` from [GitHub Releases](https://github.com/azagramac/androidtv-launcher/releases/latest) using a file manager, USB drive, *Downloader*, or *Send Files to TV* (enable **Install unknown apps** for that app when prompted).
2. **First launch (`READ_TV_LISTINGS`):** Open **Android TV Launcher** and accept the system permission prompt. This enables native Android TV channels (`YouTube`, `Spotify`, and `Jellyfin` if you do not set an API key). If denied, the launcher still works without crashing.
3. **Set as default Home screen:** Press the **Home** button on your remote and select **Android TV Launcher → Always**. *(Only if your firmware blocks the Home chooser, use Sections 1–4 via ADB below.)*
4. **Automatic `speed-profile` compilation:** Right after sideloading, Android starts in `verify` mode. On first launch, `androidx.profileinstaller` installs the bundled `assets/dexopt/baseline.prof`, and Android 14 compiles it automatically to **`speed-profile`** during the first idle cycle (`bg-dexopt-job`) while plugged in.
5. **Updates & OTA permission:** Subsequent updates arrive automatically via the **built-in OTA updater** (preserving all settings and API keys). The **first time** you tap **Update**, Android TV 14 will ask you to enable **Install unknown apps** (`REQUEST_INSTALL_PACKAGES`) for **Android TV Launcher**; the launcher opens the exact system screen automatically. Note that **uninstalling** the app deletes all local settings, `.version`, and any backup inside `Android/data/dev.azagra.tvlauncher/`.

---

## 🔐 Permissions Overview

| Permission | Type | Why it is needed | How to grant |
| --- | --- | --- | --- |
| **`REQUEST_INSTALL_PACKAGES`** *(Install unknown apps)* | Special app access | Required to install downloaded `.apk` updates through the **built-in OTA updater** | Prompted automatically on first OTA update (**Settings → Apps → Special app access → Install unknown apps → Android TV Launcher → Allow**), or via ADB: `adb shell appops set dev.azagra.tvlauncher REQUEST_INSTALL_PACKAGES allow` |
| **`READ_TV_LISTINGS`** | Runtime | Reads native Android TV home channels (`YouTube`, `Spotify`, and `Jellyfin` when no API key is set) | Prompted on first launch, or via ADB: `adb shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS` |
| **`REQUEST_DELETE_PACKAGES`** | Install-time | Opens Android's standard uninstall dialog when you pick **Uninstall** from an app's long-press menu | Granted automatically at install (always asks user confirmation before uninstalling any app) |
| **`INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE`** | Install-time | Optional Jellyfin/TMDB API calls, per-boot GitHub Releases OTA check, Wi-Fi/Ethernet status, and VPN badge (`TRANSPORT_VPN`) | Granted automatically at install |
| **`READ_EPG_DATA`** | Install-time | Companion permission for native Android TV preview program rows | Granted automatically at install (cannot be changed with `pm grant`) |

---

## 1. Enable ADB Debugging on the TV Box

1. Go to **Settings → Device Preferences → About**.
2. Click **Build** 7 times until Developer Options are enabled.
3. Go to **Settings → Device Preferences → Developer options** and enable **USB / Network debugging**.

## 2. Connect & Install the APK

```bash
adb connect <TV_BOX_IP>:5555
adb -s <TV_BOX_IP>:5555 install -r androidtv-launcher-v1.1.4-release.apk
```

*(Local build output: `app/build/outputs/apk/release/AndroidTvLauncher-release.apk`.)*

## 3. Grant Required Permissions via ADB (TV Listings & OTA Updates)

```bash
# Native Android TV channels (YouTube, Spotify, Jellyfin fallback)
adb -s <TV_BOX_IP>:5555 shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS

# Optional: pre-authorize built-in OTA updates (Install unknown apps)
adb -s <TV_BOX_IP>:5555 shell appops set dev.azagra.tvlauncher REQUEST_INSTALL_PACKAGES allow
```

*(Note: `com.android.providers.tv.permission.READ_EPG_DATA` is an install-time permission declared in `AndroidManifest.xml` and cannot be changed with `pm grant`.)*

## 4. Set as Default Launcher

```bash
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

If pressing **Home** still opens the stock launcher, disable `com.google.android.tvlauncher` for user `0`:

```bash
adb -s <TV_BOX_IP>:5555 shell pm disable-user --user 0 com.google.android.tvlauncher
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

## 5. ART Baseline Profile (`speed-profile`)

Every release APK bundles `assets/dexopt/baseline.prof` covering `dev.azagra.tvlauncher/**` and hot Compose/Coil paths via `androidx.profileinstaller`. Android 14 compiles it automatically to **`speed-profile`** during the first idle cycle (`bg-dexopt-job`).

To inspect current status:

```bash
adb -s <TV_BOX_IP>:5555 shell "dumpsys package dev.azagra.tvlauncher | grep -A 5 'Dexopt state'"
```

*(Optional, testing only: `adb -s <TV_BOX_IP>:5555 shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher`.)*

## 6. Configure Jellyfin & TMDB (Optional)

Configure **Jellyfin API Key** and/or **TMDB API Key** directly from **Settings → Content providers** on the TV (see [**`docs/PROVIDERS.md`**](PROVIDERS.md)), or restore `tv_launcher_backup.json` via **Settings → Import**:

```json
{
  "app": "dev.azagra.tvlauncher",
  "version": 1,
  "iconStyle": "ROUNDED_22",
  "appsThemeMode": "AUTO",
  "showContentPreview": true,
  "showNonTvApps": false,
  "pinned": ["com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.tv.tdtspain", "org.jellyfin.androidtv"],
  "tmdbApiKey": "<OPTIONAL_TMDB_KEY_OR_BEARER>"
}
```

```bash
adb -s <TV_BOX_IP>:5555 push tv_launcher_backup.json /sdcard/Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json
```

---

## 🔄 Testing the Built-In OTA Updater via ADB

The OTA updater runs once per boot **5 minutes after device boot** (with a minimum `20 s` quiet window after launching the app so cold start and benchmarks are unaffected).

```bash
adb -s <TV_BOX_IP>:5555 shell uptime
adb -s <TV_BOX_IP>:5555 logcat -d -v time -s TvLauncherDiag:I | grep -i "ota"
```

Expected diagnostic tags:
- `otaChecked | installed=... remote=... stableOpt=... show=true/false`
- `otaUpToDate | installed=...`
- `otaDismissed | remote=... for=48h`
- `otaDownloaded | file=... bytes=...`
- `otaPermissionRequired | unknownSourcesOpened=...`
- `otaInstallLaunched | file=...`

To capture the OTA dialog:
```bash
adb -s <TV_BOX_IP>:5555 exec-out screencap -p > ota-dialog.png
```

---

## 🔍 Diagnostics & 60 FPS Profiling

### Structured Logcat (`TvLauncherDiag`)
```bash
adb -s <TV_BOX_IP>:5555 logcat -c
adb -s <TV_BOX_IP>:5555 logcat -v time -s TvLauncherDiag:I AndroidRuntime:E
```

*(Per-key `[KEY]` logs are gated behind `Log.isLoggable("TvLauncherDiag", Log.VERBOSE)` to avoid UI-thread formatting overhead during navigation.)*

### Live Frame-Time Benchmark (`tools/bench.py`)
```bash
python3 tools/bench.py --serial <TV_BOX_IP>:5555 --series 3 --settle 5 --out bench-current.json
python3 tools/bench.py --compare bench-base.json bench-current.json
```

### Live Idle Check (Target: `0.0%` CPU)
```bash
adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher reset >/dev/null
sleep 8
adb -s <TV_BOX_IP>:5555 shell dumpsys gfxinfo dev.azagra.tvlauncher | grep -E "Total frames rendered|Janky frames"
adb -s <TV_BOX_IP>:5555 shell top -H -n 1 -b -p "$(adb -s <TV_BOX_IP>:5555 shell pidof dev.azagra.tvlauncher | tr -d '\r')" | head -n 15
```

---

## ↩️ Revert to Stock Launcher (`com.google.android.tvlauncher`)

```bash
adb -s <TV_BOX_IP>:5555 shell pm enable com.google.android.tvlauncher
adb -s <TV_BOX_IP>:5555 shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
adb -s <TV_BOX_IP>:5555 shell input keyevent KEYCODE_HOME
```

Optional uninstall:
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
