package dev.azagra.tvlauncher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.BufferOverflow
import java.io.File
import java.text.Collator

/**
 * Repositorio de aplicaciones 100 % por eventos:
 *  - Lista cargada en Dispatchers.IO (PackageManager nunca toca el hilo principal).
 *  - BroadcastReceiver ACTION_PACKAGE_* registrado solo mientras la UI es visible.
 *  - LruCache acotadas para iconos, banners y color dominante.
 * Usa siempre ApplicationContext.
 */
@OptIn(FlowPreview::class)
class TvAppRepository(context: Context, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    private val _apps = MutableStateFlow<List<TvAppInfo>>(emptyList())
    val apps: StateFlow<List<TvAppInfo>> = _apps

    private val _wireGuardPackage = MutableStateFlow<String?>(resolveInstalledWireGuardPackage())
    val wireGuardPackage: StateFlow<String?> = _wireGuardPackage

    private val iconCache = LruCache<String, ImageBitmap>(160)
    private val bannerCache = LruCache<String, ImageBitmap>(160)
    private val accentCache = LruCache<String, Pair<Int, Int>>(160)
    private val noBanner = HashSet<String>()

    @Volatile private var showNonTv = false
    @Volatile private var receiver: BroadcastReceiver? = null
    @Volatile private var loadedOnce = false
    private val refreshRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        // Ráfagas de eventos de paquetes (instalaciones masivas) se agrupan en una sola recarga.
        scope.launch(Dispatchers.IO) {
            refreshRequests.debounce(250).collect {
                _wireGuardPackage.value = resolveInstalledWireGuardPackage()
                _apps.value = load()
                loadedOnce = true
            }
        }
    }

    fun setShowNonTvApps(value: Boolean) {
        if (showNonTv != value) {
            showNonTv = value
            refreshRequests.tryEmit(Unit)
        }
    }

    /**
     * Registra/desregistra el receiver con la visibilidad de la UI.
     * Patrón forkyhome-launcher: evita recargar PackageManager en cada onStart si ya se cargó
     * y no hubo cambios de paquetes, dejando el retorno a Inicio libre a 60 Hz.
     */
    fun setUiVisible(visible: Boolean) {
        if (visible) {
            if (receiver == null) register()
            _wireGuardPackage.value = resolveInstalledWireGuardPackage()
            if (!loadedOnce) refreshRequests.tryEmit(Unit)
        } else {
            receiver?.let { runCatching { appContext.unregisterReceiver(it) } }
            receiver = null
        }
    }

    private fun register() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val pkg = intent?.data?.schemeSpecificPart
                if (pkg != null) invalidate(pkg)
                refreshRequests.tryEmit(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(appContext, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    private fun invalidate(pkg: String) {
        synchronized(noBanner) { noBanner.remove(pkg) }
        bannerCache.remove(pkg)
        accentCache.remove(pkg)
    }

    private fun queryActivities(category: String): List<ResolveInfo> =
        pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category),
            PackageManager.ResolveInfoFlags.of(0),
        )

    private fun load(): List<TvAppInfo> {
        val own = appContext.packageName
        val tv = queryActivities(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvKeys = tv.mapTo(HashSet()) { "${it.activityInfo.packageName}/${it.activityInfo.name}" }
        val all = if (showNonTv) tv + queryActivities(Intent.CATEGORY_LAUNCHER) else tv
        val collator = Collator.getInstance()
        return all.asSequence()
            .filter { it.activityInfo.packageName != own }
            .distinctBy { "${it.activityInfo.packageName}/${it.activityInfo.name}" }
            .map { ri ->
                val ai = ri.activityInfo
                val key = "${ai.packageName}/${ai.name}"
                val (primaryAccent, secondaryAccent) = extractAccentPairSync(ai.packageName)
                TvAppInfo(
                    packageName = ai.packageName,
                    activityName = ai.name,
                    label = ri.loadLabel(pm).toString(),
                    isTvApp = key in tvKeys,
                    icon = loadIcon(ri, key),
                    banner = loadBannerSync(ri, ai.packageName),
                    accentColor = primaryAccent,
                    accentSecondaryColor = secondaryAccent,
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
            .toList()
    }

    private fun loadIcon(ri: ResolveInfo, key: String): ImageBitmap? {
        // La clave incluye la fecha del APK para invalidar tras actualizaciones aunque no hayamos visto el evento.
        val mtime = runCatching { File(ri.activityInfo.applicationInfo.sourceDir).lastModified() }.getOrDefault(0L)
        val cacheKey = "$key@$mtime"
        iconCache.get(cacheKey)?.let { return it }
        val bmp = runCatching { ri.loadIcon(pm).toBitmap(ICON_PX, ICON_PX) }.getOrNull() ?: return null
        // Copia HARDWARE: textura en GPU, fuera del heap Java.
        val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        val out = (hw ?: bmp).asImageBitmap()
        if (hw != null) bmp.recycle()
        iconCache.put(cacheKey, out)
        return out
    }

    /** Par de colores vibrantes (primario, secundario) para bordes y auras en gradiente (p. ej. Jellyfin violeta + cian). */
    private fun extractAccentPairSync(packageName: String): Pair<Int, Int> {
        accentCache.get(packageName)?.let { return it }
        val known = KNOWN_BRAND_COLOR_PAIRS[packageName]
        val pair = known ?: runCatching {
            val drawable = runCatching { pm.getApplicationBanner(packageName) }.getOrNull()
                ?: pm.getApplicationIcon(packageName)
            val small = drawable.toBitmap(48, 48)
            val p = Palette.from(small).maximumColorCount(12).generate()
            small.recycle()
            pickVibrantPair(p)
        }.getOrNull() ?: (DEFAULT_ACCENT to DEFAULT_ACCENT)
        accentCache.put(packageName, pair)
        return pair
    }

    private fun pickVibrantPair(palette: Palette): Pair<Int, Int>? {
        val good = listOfNotNull(
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.dominantSwatch,
        ).filter { s ->
            val hsl = s.hsl
            hsl[1] >= 0.25f && hsl[2] in 0.18f..0.85f
        }
        val primary = good.firstOrNull()?.rgb ?: palette.vibrantSwatch?.rgb ?: palette.dominantSwatch?.rgb ?: return null
        val secondary = good.drop(1).firstOrNull { it.rgb != primary }?.rgb ?: primary
        return primary to secondary
    }

    suspend fun accentColor(packageName: String): Int = withContext(Dispatchers.Default) {
        extractAccentPairSync(packageName).first
    }

    private fun loadBannerSync(ri: ResolveInfo, packageName: String): ImageBitmap? {
        bannerCache.get(packageName)?.let { return it }
        if (synchronized(noBanner) { packageName in noBanner }) return null
        val drawable = runCatching { ri.activityInfo.loadBanner(pm) }.getOrNull()
            ?: runCatching { pm.getApplicationBanner(packageName) }.getOrNull()
        val bmp = drawable?.let { d ->
            runCatching { d.toBitmap(BANNER_W, BANNER_H) }.getOrNull()
        }
        return if (bmp == null) {
            synchronized(noBanner) { noBanner.add(packageName) }
            null
        } else {
            val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
            val out = (hw ?: bmp).asImageBitmap()
            if (hw != null) bmp.recycle()
            bannerCache.put(packageName, out)
            out
        }
    }

    /** Banner Leanback oficial de la app, o null si no declara ninguno. */
    suspend fun banner(packageName: String): ImageBitmap? = withContext(Dispatchers.IO) {
        bannerCache.get(packageName)?.let { return@withContext it }
        if (synchronized(noBanner) { packageName in noBanner }) return@withContext null
        val drawable = runCatching { pm.getApplicationBanner(packageName) }.getOrNull()
        val bmp = drawable?.let { d ->
            runCatching { d.toBitmap(BANNER_W, BANNER_H) }.getOrNull()
        }
        if (bmp == null) {
            synchronized(noBanner) { noBanner.add(packageName) }
            null
        } else {
            val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
            val out = (hw ?: bmp).asImageBitmap()
            if (hw != null) bmp.recycle()
            bannerCache.put(packageName, out)
            out
        }
    }

    fun launchApp(app: TvAppInfo) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(if (app.isTvApp) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val res = runCatching { appContext.startActivity(i) }
        TvDiagLog.action("launchApp", "pkg=${app.packageName} act=${app.activityName} tv=${app.isTvApp} ok=${res.isSuccess} err=${res.exceptionOrNull()?.message}")
    }

    fun openAppInfo(packageName: String) {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val res = runCatching { appContext.startActivity(i) }
        TvDiagLog.action("openAppInfo", "pkg=$packageName ok=${res.isSuccess} err=${res.exceptionOrNull()?.message}")
    }

    fun uninstall(packageName: String) {
        val i = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val res = runCatching { appContext.startActivity(i) }
        TvDiagLog.action("uninstall", "pkg=$packageName ok=${res.isSuccess} err=${res.exceptionOrNull()?.message}")
    }

    fun isDeveloperOptionsAvailable(): Boolean = runCatching {
        val enabled = Settings.Global.getInt(
            appContext.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            0,
        ) == 1
        enabled && Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).resolveActivity(pm) != null
    }.getOrDefault(false)

    private fun resolveInstalledWireGuardPackage(): String? {
        for (pkg in WIREGUARD_PACKAGES) {
            val found = runCatching {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            }.isSuccess
            if (found) return pkg
        }
        return null
    }

    /**
     * Abre directamente la interfaz Android TV de WireGuard (`TvMainActivity` en `com.wireguard.android`
     * o `.debug`) si está instalada; en caso contrario cae a los ajustes VPN/Red del sistema.
     */
    fun openWireGuardOrVpnSettings() {
        val pkg = _wireGuardPackage.value ?: resolveInstalledWireGuardPackage()?.also { _wireGuardPackage.value = it }
        if (pkg != null) {
            val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            val candidates = listOfNotNull(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                    .setComponent(ComponentName(pkg, WIREGUARD_TV_ACTIVITY))
                    .addFlags(flags),
                pm.getLeanbackLaunchIntentForPackage(pkg)?.addFlags(flags),
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(ComponentName(pkg, WIREGUARD_MAIN_ACTIVITY))
                    .addFlags(flags),
                pm.getLaunchIntentForPackage(pkg)?.addFlags(flags),
            )
            for (intent in candidates) {
                if (intent.resolveActivity(pm) != null) {
                    val res = runCatching { appContext.startActivity(intent) }
                    TvDiagLog.action("openWireGuard", "pkg=$pkg component=${intent.component} ok=${res.isSuccess}")
                    if (res.isSuccess) return
                }
            }
        }
        openSystemSettings(
            Settings.ACTION_VPN_SETTINGS,
            Settings.ACTION_WIRELESS_SETTINGS,
        )
    }

    /** Prueba cada Intent en orden y cae a ACTION_SETTINGS si el firmware TV no expone el acceso directo. */
    fun openSystemSettings(vararg actions: String) {
        val candidates = actions.toList() + Settings.ACTION_SETTINGS
        for (action in candidates) {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = intent.resolveActivity(pm)
            if (resolved != null) {
                val res = runCatching { appContext.startActivity(intent) }
                TvDiagLog.settings("openSystemSettings", "action=$action resolved=$resolved ok=${res.isSuccess} err=${res.exceptionOrNull()?.message}")
                if (res.isSuccess) return
            } else {
                TvDiagLog.settings("openSystemSettings", "action=$action resolved=null (skip)")
            }
        }
    }

    private companion object {
        const val ICON_PX = 160
        const val BANNER_W = 480
        const val BANNER_H = 270
        const val DEFAULT_ACCENT = 0xFF3B82F6.toInt()

        // Pares de colores vibrantes de marca (primario -> secundario) para bordes y halos en gradiente.
        val KNOWN_BRAND_COLOR_PAIRS = mapOf(
            "org.jellyfin.androidtv" to (0xFF9D4EDD.toInt() to 0xFF00B4D8.toInt()),
            "org.jellyfin.androidtv.debug" to (0xFF9D4EDD.toInt() to 0xFF00B4D8.toInt()),
            "com.disney.disneyplus" to (0xFF00D2D3.toInt() to 0xFF1CE783.toInt()),
            "com.amazon.amazonvideo.livingroom" to (0xFF00A8E1.toInt() to 0xFF38BDF8.toInt()),
            "com.google.android.youtube.tv" to (0xFFFF2A2A.toInt() to 0xFFFF6B6B.toInt()),
            "com.google.android.youtube" to (0xFFFF2A2A.toInt() to 0xFFFF6B6B.toInt()),
            "com.android.vending" to (0xFF34A853.toInt() to 0xFF4285F4.toInt()),
            "com.google.android.play.games" to (0xFF00C853.toInt() to 0xFF69F0AE.toInt()),
            "com.netflix.ninja" to (0xFFE50914.toInt() to 0xFFFF4D4D.toInt()),
            "com.wbd.stream" to (0xFF2B6CFF.toInt() to 0xFF7C3AED.toInt()),
            "com.spotify.tv.android" to (0xFF1DB954.toInt() to 0xFF4ADE80.toInt()),
            "com.plexapp.android" to (0xFFE5A00D.toInt() to 0xFFFDE047.toInt()),
            "org.xbmc.kodi" to (0xFF17B2E7.toInt() to 0xFF38BDF8.toInt()),
            "tv.twitch.android.app" to (0xFF9146FF.toInt() to 0xFFC084FC.toInt()),
            "com.wireguard.android" to (0xFFC81D25.toInt() to 0xFFF43F5E.toInt()),
            "com.wireguard.android.debug" to (0xFFC81D25.toInt() to 0xFFF43F5E.toInt()),
        )

        val WIREGUARD_PACKAGES = listOf(
            "com.wireguard.android",
            "com.wireguard.android.debug",
        )
        const val WIREGUARD_TV_ACTIVITY = "com.wireguard.android.activity.TvMainActivity"
        const val WIREGUARD_MAIN_ACTIVITY = "com.wireguard.android.activity.MainActivity"
    }
}
