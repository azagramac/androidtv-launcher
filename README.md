# Android TV Launcher (Nokia Streaming Box 8010 · Android TV 14)

Launcher para Android TV en Jetpack Compose + Material 3 Expressive, calibrado para Amlogic S905X4-K / Mali-G31 MP2 (4K@60 Hz). Distribución por *sideload* / ADB.

- `applicationId`: `dev.azagra.tvlauncher` · `minSdk 34` · `targetSdk 34` · `compileSdk 37.1`
- Kotlin 2.4.21, AGP 9.5.0, Gradle 9.8.2, Compose BOM 2026.11.01, M3 1.5.0, TV Material 1.1.0, Coil 3.7.0
- Informe de reutilización: [AUDIT_REPORT.md](AUDIT_REPORT.md)

## Arquitectura

```
TvLauncherApp (DI manual + ImageLoader Coil 3)
 └─ TvLauncherContainer
     ├─ TvAppRepository        PackageManager (IO) + receiver ACTION_PACKAGE_* + LruCache iconos/banner/color
     ├─ TvPreviewRepository    ContentResolver (IO, LIMIT 10) sobre TvContractCompat + ContentObserver
     ├─ NetworkStatusRepository NetworkCallback por defecto (Ethernet / Wi-Fi RSSI)
     ├─ SystemClockRepository  BroadcastReceiver TIME_TICK/TIME_CHANGED/TIMEZONE_CHANGED
     └─ TvSettingsStore        DataStore Preferences
TvLauncherViewModel → StateFlow<TvLauncherUiState> (@Immutable) → TvLauncherRoot (Compose TV)
```

Sin `while(true)`, sin `delay()` de vigilancia, sin blur. Todo es dirigido por eventos.

## Compilar

Requiere JDK 17+ y Android SDK con `platforms;android-35` (`ANDROID_HOME` o `local.properties` con `sdk.dir`).

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

Firma: sin `keystore.properties` el release se firma con la clave *debug* (válido para sideload). Para clave propia crea `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; está en `.gitignore`).

R8 (`isMinifyEnabled`, `isShrinkResources`) y el Baseline Profile (`app/src/main/baseline-prof.txt` + `profileinstaller`) se aplican en release. Para compilar AOT en el dispositivo tras instalar: `adb shell cmd package compile -m speed-profile -f dev.azagra.tvlauncher`.

## Idiomas

`values/` (inglés, por defecto), `values-es/` y `values-es-rES/` (castellano de España), `values-fr`, `values-de`, `values-pt`, `values-it`, `values-zh`, `values-ja`. No existe ninguna variante de español latino.

## Guía de despliegue ADB (Nokia Streaming Box 8010 · Android 14)

1. En la TV Box: *Ajustes → Preferencias del dispositivo → Acerca de* → pulsar 7 veces en *Compilación* → *Opciones de desarrollador* → activar **Depuración USB/de red**.
2. Conectar y verificar:
   ```bash
   adb connect <IP_DE_LA_NOKIA>:5555
   adb devices
   ```
3. Instalar el APK:
   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
4. Conceder permisos de lectura de canales TV:
   ```bash
   adb shell pm grant dev.azagra.tvlauncher android.permission.READ_TV_LISTINGS
   adb shell pm grant dev.azagra.tvlauncher com.android.providers.tv.permission.READ_EPG_DATA
   ```
5. Anotar el launcher actual (para poder revertir):
   ```bash
   adb shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME
   ```
   (Normalmente `com.google.android.tvlauncher/.MainActivity` o `com.google.android.apps.tv.launcherx/...`.)
6. Activar como launcher predeterminado:
   ```bash
   adb shell cmd package set-home-activity dev.azagra.tvlauncher/.MainActivity
   adb shell input keyevent KEYCODE_HOME
   ```
   Si el sistema sigue abriendo el launcher original al pulsar Inicio, desactívalo para el usuario 0 (sustituye por el paquete del paso 5):
   ```bash
   adb shell pm disable-user --user 0 com.google.android.tvlauncher
   ```
7. **Revertir al launcher original**:
   ```bash
   adb shell pm enable com.google.android.tvlauncher
   adb shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
   adb uninstall dev.azagra.tvlauncher      # opcional
   adb shell input keyevent KEYCODE_HOME
   ```
   (Google TV: `com.google.android.apps.tv.launcherx` y su actividad de Home del paso 5.)

### Nota sobre la vista previa de contenido
Android solo entrega a un launcher de terceros los canales/programas de **otras** apps si el sistema concede el acceso a `TvProvider`. Según el firmware de la Nokia 8010 puede bastar con `READ_TV_LISTINGS` (paso 4) o puede estar restringido a apps de sistema. En ambos casos el launcher degrada a la tarjeta de **banner Leanback** de la app con botón *Abrir*, sin datos inventados.

## Uso con mando

- **Menú** o pulsación larga de OK sobre una app: Abrir · Fijar/Desfijar · Mover · Información · Desinstalar.
- **Atrás** vuelve a *Inicio*; **Inicio** con el launcher abierto también.
- Ajustes: accesos reales a Ajustes, Pantalla, Wi-Fi y Todas las aplicaciones; estilo de contenedor, vista previa, apps que no son de TV y exportar/importar (`Android/data/dev.azagra.tvlauncher/files/Documents/tv_launcher_backup.json`).
