# Content Providers Guide (Jellyfin & TMDB)

You can configure **Jellyfin** and **TMDB** directly from the TV interface (**Settings → Content providers**) — no JSON editing or ADB required.

> [!TIP]
> Typing long API keys with a TV D-Pad is slow. Open the **Google TV** app on your phone (or Android TV Remote), tap the **keyboard icon**, and paste the URL/token directly into the TV text field.

---

## 1. Jellyfin (Local Library & Diagonal Poster Collage)

Connecting your local Jellyfin server enables the *"Recently added in Jellyfin"* carousel (Movies & Series with playback progress bars), the tilted diagonal poster collage wallpaper, and direct deep-linking into `StartupActivity`.

### How to get your Jellyfin API Key
1. Open your Jellyfin web interface (e.g. `http://192.168.1.100:8096`) and log in as an administrator.
2. Go to **Dashboard** (top-left menu) → **Advanced** → **API Keys**.
3. Click the **`+`** button, name it `Android TV Launcher`, and save.
4. Copy the generated **API Key** (32-character hex token).

### How to enter it in the launcher
1. On your TV, go to **Settings** (top bar) → **Content providers → Jellyfin server**.
2. Fill in:
   - **Server URL:** e.g. `http://192.168.1.100:8096` (include `http://` or `https://` and port, no trailing slash needed).
   - **API Key / Token:** paste the token from step 4.
   - **User ID:** *(Optional)* leave blank to auto-detect the first user on your server.
3. Select **Save**. The launcher immediately invalidates any cached/offline state and loads your library in the background.

> [!NOTE]
> If your NAS is powered off or unreachable, Jellyfin times out cleanly in `2.5 s`, activates a `60 s` RAM cooldown, and falls back to the soft brand wallpaper (`AmbientBrandOnly`) without ever slowing down Prime Video, Disney+, or other apps.

---

## 2. TMDB API (Prime Video, Disney+, Netflix, Max, Apple TV+, SkyShowtime)

On Android TV 14, `TvProvider` restricts third-party launchers from reading other apps' channels. Configuring a free personal **TMDB** key unlocks trending & new-release carousels (`es-ES` / `ES`) and full-screen 16:9 backdrops for supported streaming apps.

### How to get a free TMDB API Key
1. Create a free account (or sign in) at [themoviedb.org](https://www.themoviedb.org/).
2. Go to **Profile → Settings → API** ([themoviedb.org/settings/api](https://www.themoviedb.org/settings/api)).
3. Request a **Developer** API key (personal / non-commercial use is free and approved immediately).
4. Copy either:
   - **API Key (v3 auth)** (short 32-character hex key), **or**
   - **API Read Access Token (v4 auth)** (long JWT Bearer token).
   Both formats are auto-detected by the launcher.

### How to enter it in the launcher
1. On your TV, go to **Settings → Content providers → TMDB API**.
2. Paste your v3 API Key or v4 Read Access Token and select **Save**.
3. *(Optional for self-builds)*: if the APK was already compiled with `TMDB_API_KEY` in `local.properties` or GitHub Secrets, the drawer shows **Built-in** and works automatically without entering a key. Leaving the field empty uses the built-in key.

---

## 3. Backup & Portability

Both Jellyfin and TMDB settings are stored locally in Jetpack DataStore and automatically included when you use **Settings → Export / Import** (`tv_launcher_backup.json`), so migrating to another TV box takes one click.

---

## 4. Automatic ART `speed-profile` Optimization

Every release APK bundles `assets/dexopt/baseline.prof` + `androidx.profileinstaller`.
- **Automatic (zero user action):** On first launch, `ProfileInstaller` installs the profile in the background. The first time the TV box is **idle while plugged in** (Android 14's `bg-dexopt-job`), ART automatically compiles the app to **`speed-profile`**.
- **Cannot be forced from inside the app:** Android restricts `cmd package compile` to `shell`/`root` for security reasons.
- **Optional instant compilation (ADB):** Only needed if you want `speed-profile` active *immediately* right after sideloading without waiting for the first idle cycle:
  ```bash
  adb -s <TV_BOX_IP>:5555 shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher
  ```
