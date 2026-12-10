# ADB Deployment & Revert Guide (Android TV 14)

Complete reference for installing **Android TV Launcher** via ADB, setting it as the default Home screen (replacing `com.google.android.tvlauncher`), granting TV preview permissions, optimizing ART compilation, and reverting back to the stock launcher at any time.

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
adb install -r androidtv-launcher-v1.0.0-release.apk
```

*(If installing a local build: `adb install -r app/build/outputs/apk/release/AndroidTvLauncher-release.apk`.)*

## 4. Grant TV Channel Preview Permission

```bash
adb shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
```

*(Note: `com.android.providers.tv.permission.READ_EPG_DATA` is an install-time permission declared in `AndroidManifest.xml` and is granted automatically on install; `pm grant` only applies to runtime permissions like `READ_TV_LISTINGS`.)*

> [!NOTE]
> Android only exposes other apps' `TvProvider` channels/programs to a third-party launcher if the firmware permits it. Depending on the device firmware (e.g., Nokia Streaming Box 8010), `READ_TV_LISTINGS` may be sufficient or `TvProvider` may remain restricted to system-signed apps. When unavailable, the launcher automatically falls back to the app's Leanback banner card with a direct **Open** button.

## 5. Set as Default Launcher

Verify the current Home activity (expected: `com.google.android.tvlauncher/.MainActivity`):

```bash
adb shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME
```

Set **Android TV Launcher** as the default Home activity and press Home:

```bash
adb shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
adb shell input keyevent KEYCODE_HOME
```

If pressing the **Home** button on the remote still opens the stock launcher, disable `com.google.android.tvlauncher` for user `0`:

```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell input keyevent KEYCODE_HOME
```

## 6. (Optional) Pre-Compile ART Baseline Profile

Force immediate AOT compilation using the bundled Baseline Profile for fastest cold starts:

```bash
adb shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher
```

---

## ↩️ Revert to Stock Launcher (`com.google.android.tvlauncher`)

Run these commands to restore the original Android TV launcher at any time:

```bash
adb shell pm enable com.google.android.tvlauncher
adb shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
adb shell input keyevent KEYCODE_HOME
```

To also uninstall **Android TV Launcher** (optional):

```bash
adb uninstall dev.azagra.tvlauncher
```

---

## 🎮 Remote Control Reference

- **Long-press `OK`** or **`Menu`** on any app card: Open · Pin/Unpin · Move Left/Right · App Info · Uninstall.
- **`Back`** or **`Home`**: Returns to **Home** from Apps or Settings without closing the launcher.
- **Settings Drawer**: Direct intents to System Settings, Display, Wi-Fi, and All Apps; icon container style, content preview toggle, non-TV apps toggle, and JSON backup/restore (`Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json`).
