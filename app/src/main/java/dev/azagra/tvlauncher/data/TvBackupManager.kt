package dev.azagra.tvlauncher.data

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object TvBackupManager {
    const val APP_ID = "dev.azagra.tvlauncher"
    const val VERSION = 1
    const val FILE_NAME = "tv_launcher_backup.json"
    private const val MAX_BYTES = 256 * 1024

    fun encode(s: TvLauncherSettings): String {
        val pinned = JSONArray().also { a -> s.pinnedPackages.forEach { a.put(it) } }
        val json = JSONObject()
            .put("app", APP_ID)
            .put("version", VERSION)
            .put("iconStyle", s.iconStyle.name)
            .put("appsThemeMode", s.appsThemeMode.name)
            .put("showContentPreview", s.showContentPreview)
            .put("showNonTvApps", s.showNonTvApps)
            .put("pinned", pinned)
        if (s.jellyfinUrl.isNotBlank()) json.put("jellyfinUrl", s.jellyfinUrl)
        if (s.jellyfinApiKey.isNotBlank()) json.put("jellyfinApiKey", s.jellyfinApiKey)
        if (s.jellyfinUserId.isNotBlank()) json.put("jellyfinUserId", s.jellyfinUserId)
        if (s.tmdbApiKey.isNotBlank()) json.put("tmdbApiKey", s.tmdbApiKey)
        return json.toString(2)
    }

    /** Devuelve null si el JSON es inválido o pertenece a otra app/versión. */
    fun decode(raw: String): TvLauncherSettings? {
        if (raw.length > MAX_BYTES) return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (o.optString("app") != APP_ID || o.optInt("version", -1) != VERSION) return null
        val style = runCatching { IconContainerStyle.valueOf(o.getString("iconStyle")) }.getOrNull()
            ?: return null
        val themeMode = o.optString("appsThemeMode", AppsThemeMode.AUTO.name)
            .let { runCatching { AppsThemeMode.valueOf(it) }.getOrDefault(AppsThemeMode.AUTO) }
        val arr = o.optJSONArray("pinned") ?: return null
        val pinned = (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }.distinct()
        return TvLauncherSettings(
            iconStyle = style,
            appsThemeMode = themeMode,
            showContentPreview = o.optBoolean("showContentPreview", true),
            showNonTvApps = o.optBoolean("showNonTvApps", false),
            pinnedPackages = pinned,
            jellyfinUrl = o.optString("jellyfinUrl", ""),
            jellyfinApiKey = o.optString("jellyfinApiKey", ""),
            jellyfinUserId = o.optString("jellyfinUserId", ""),
            tmdbApiKey = o.optString("tmdbApiKey", ""),
        )
    }

    private fun file(context: Context): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        return File(dir, FILE_NAME)
    }

    /** Devuelve la ruta escrita o null si falla. Siempre en Dispatchers.IO. */
    suspend fun export(context: Context, s: TvLauncherSettings): String? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(context.applicationContext)
            f.parentFile?.mkdirs()
            val payload = encode(s)
            if (f.exists() && runCatching { f.readText() }.getOrNull() == payload) {
                return@runCatching f.absolutePath
            }
            // Si el archivo previo fue subido por ADB (propiedad de shell, 0644), borrarlo primero evita EACCES.
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(payload)
            if (f.exists() && !f.delete()) {
                f.writeText(payload)
                tmp.delete()
            } else if (!tmp.renameTo(f)) {
                f.writeText(payload)
                tmp.delete()
            }
            f.absolutePath
        }.onFailure { err ->
            dev.azagra.tvlauncher.TvDiagLog.settings("exportError", "${err.javaClass.simpleName}: ${err.message}")
        }.getOrNull()
    }

    suspend fun import(context: Context): TvLauncherSettings? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(context.applicationContext)
            if (f.exists() && f.length() <= MAX_BYTES) decode(f.readText()) else null
        }.getOrNull()
    }
}
