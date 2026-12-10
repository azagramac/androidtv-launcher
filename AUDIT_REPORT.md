# Informe de Auditoría — `music-app-android` y `forkyhome-launcher`

Fecha: 2026-12-10 · Destino: **Nokia Streaming Box 8010** (Amlogic S905X4-K, Mali-G31 MP2, Android TV 14)

## 1. Resumen de los repositorios auditados

| | `forkyhome-launcher` | `music-app-android` |
|---|---|---|
| Módulos | `:app` único (`dev.azagra.forkyhome`) | `:app` único, flavors `full`/`foss` |
| Arquitectura | DI manual (`Container` en `Application`), `StateFlow` + `DataStore`; sin ViewModel (estado en `Container`) | MVVM clásico; `MusicViewModel` con `mutableStateOf` y *getters* que recalculan listas (`filteredSongs`) |
| DI | Manual | Singletons `getInstance(context)` |
| Material 3 Expressive | No (Material 3 estándar, `Typography()` por defecto) | Sí (formas asimétricas, `ExperimentalMaterial3ExpressiveApi`, morphing, *wavy progress*) |
| Imágenes | Iconos propios renderizados + caché PNG en disco + `Bitmap.Config.HARDWARE` | Coil **2.7.0**, `allowHardware(false)` en servicio y widget |
| R8 / ProGuard | `isMinifyEnabled`+`isShrinkResources`, **`proguard-rules.pro` vacío** | Reglas muy amplias (`-keep class …ui.** { *; }`, `tools.**`, `library.**`…) que anulan el *shrinking* |
| Baseline Profile | `baseline-prof.txt` + `profileinstaller` + `<profileable>` | `profileinstaller` sin perfil propio |
| Versiones | AGP 8.10.1, Kotlin 2.1.21, BOM 2025.06, `compileSdk 36`, `minSdk 34` | **AGP 9.5.0, Kotlin 2.4.21, KSP 2.3.13, Gradle 9.8.2, M3 1.5.0**, catálogo `libs.versions.toml` |

## 2. Qué se recicla

| Origen | Pieza | Adaptación en `androidtv-launcher` |
|---|---|---|
| forkyhome | `Container` en `Application` (DI manual) | `TvLauncherContainer`: arranque en frío mínimo, sin Hilt (sin KSP/kapt en el camino de arranque) |
| forkyhome | `AppRepository`: `BroadcastReceiver` `ACTION_PACKAGE_*`, carga en IO, invalidación por paquete, iconos `HARDWARE` | `TvAppRepository`: `PackageManager` + `CATEGORY_LEANBACK_LAUNCHER` (+ `LAUNCHER` opcional); receiver **solo registrado con UI visible**; ráfagas agrupadas con `debounce(250)`; `LruCache` acotadas |
| forkyhome | `SettingsStore` (`DataStore Preferences` → data class) | `TvSettingsStore` + `TvLauncherSettings` (`@Immutable`) |
| forkyhome | `BackupManager` JSON versionado | `TvBackupManager`: sin cifrado ni contraseñas (innecesario en TV), validación estricta y límite de tamaño; ruta operable con D-Pad |
| forkyhome | `baseline-prof.txt`, `profileinstaller`, `<profileable android:shell>`, `stateNotNeeded`, `singleTask`, `CATEGORY_HOME` | Perfil reescrito para las clases TV; mismo manifest de launcher + `LEANBACK_LAUNCHER` |
| forkyhome | `locales_config.xml`, `localeFilters` | Reducido a los 8 idiomas permitidos |
| music | `libs.versions.toml`, AGP 9.5 (Kotlin integrado), Kotlin 2.4.21, Gradle 9.8.2, `gradle.properties` | Catálogo recortado a lo estrictamente usado; wrapper copiado |
| music | Reglas R8 de corrutinas / Okio / OkHttp | Reglas nuevas mínimas (ver `app/proguard-rules.pro`) |
| music | Tokens expresivos (`RoundedCornerShape(22.dp)` en `M3ExpressiveTileShape`, resortes) | `IconContainerStyle` (22/28/16 dp) y `MotionScheme.expressive()` |

## 3. Qué se descarta o refactoriza

| Pieza | Motivo |
|---|---|
| `WidgetController` (`AppWidgetHost`), `LockScreenService` (Accessibility), `NotificationCounter`, `IconPacks`, arrastrar-y-soltar, pager móvil | Táctil/móvil; el servicio de accesibilidad y el listener de notificaciones consumen CPU/RAM y disparan avisos de Play Protect |
| `dispatchTouchEvent` + `frameRateBoostOnTouchEnabled` + modos 120 Hz | Pensado para móvil; la Nokia 8010 va a 4K@60 Hz fijos |
| `windowShowWallpaper=true`, `LauncherApps`/`ShortcutQuery`, perfiles de trabajo | Sin fondo de pantalla ni *shortcuts* en TV; `PackageManager` basta y es más ligero |
| `delay(320L)` diferido y `normalizeOpticalSize` (recorrido de píxeles en CPU) | Se sustituye por carga única cacheada y por contenedor de tamaño uniforme |
| `MusicViewModel` con `mutableStateOf` + getters que filtran en cada lectura | Recomposiciones y trabajo repetido; sustituido por `StateFlow` inmutable (`TvLauncherUiState`, `@Immutable`) con `combine` |
| Coil 2.7.0 con `allowHardware(false)` | Actualizado a **Coil 3.7.0**, `allowHardware(true)` global, caché de memoria ≤ 15 % |
| Stack de audio (Media3, jaudiotagger, Room 3, Gson, Nothing Glyph, widgets, IA) | Fuera de alcance; ~90 % del tamaño del APK de la app de música |
| ProGuard con `-keep class …ui.** { *; }` y paquetes completos | Impide el *shrinking*; reglas nuevas solo para lo necesario |
| `values-pt-rBR`, `ar`, `fa`, `pl`, `ru` y `values-es` genérico de la app móvil | Fuera de la política de idiomas |
| `minSdk 33/34`, `targetSdk 36/37` | Ahora `minSdk 30`, `targetSdk 34` (Android 11–14+) |
| `Dispatchers.Default` en `Container.scope` para trabajo de I/O (forkyhome) | I/O explícito en `Dispatchers.IO`; `Default` solo para `Palette` |

## 4. Mejoras aplicadas por el rendimiento en Mali-G31 MP2 / Cortex-A55

- **Cero polling**: red (`registerDefaultNetworkCallback`), hora (`TIME_TICK/TIME_CHANGED/TIMEZONE_CHANGED`), paquetes (`ACTION_PACKAGE_*`) y canales TV (`ContentObserver`). Todos se registran/desregistran con `awaitClose` o con `onStart/onStop`.
- **Sin blur/`RenderEffect`**: fondo OLED `#07080B` + gradiente radial animado (solo se invalida el *draw*) + elevación tonal.
- **Foco D-Pad en GPU**: escala/borde mediante `graphicsLayer` (tv `Surface` y *springs* propios en las píldoras), lectura de `State` en bloques de capa/dibujo.
- **Debounce 190 ms + `flatMapLatest`** al mover el foco: se cancela la consulta anterior a `ContentResolver`.
- **Memoria**: iconos `HARDWARE` (texturas fuera del heap Java), `LruCache` de 160/24/160 entradas, Coil ≤ 15 % RAM y 50 MB de disco, póster `RGB_565`.
- **Arranque**: Baseline Profile + R8 con *shrinking* real.

## 5. Límite conocido (honestidad técnica)

`TvProvider` solo devuelve a un tercero los datos de **otras** apps si el sistema le concede acceso (`READ_TV_LISTINGS` concedido por ADB, y según el firmware de la Nokia puede exigir además `ACCESS_ALL_EPG_DATA`, que es de sistema). Si el acceso se deniega o la app no publica canales, el launcher muestra el **fallback de banner Leanback** sin inventar datos. Hay que **validar en el dispositivo real**.
