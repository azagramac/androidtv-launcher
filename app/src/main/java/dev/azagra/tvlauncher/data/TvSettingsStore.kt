package dev.azagra.tvlauncher.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Borra la URL, el token y el usuario que guardaban versiones anteriores. */
private val removeJellyfinCredentials = object : DataMigration<Preferences> {
    private val keys = listOf("jellyfin_url", "jellyfin_api_key", "jellyfin_user_id").map(::stringPreferencesKey)

    override suspend fun shouldMigrate(currentData: Preferences) = keys.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply { keys.forEach { remove(it) } }.toPreferences()

    override suspend fun cleanUp() = Unit
}

private val Context.tvStore: DataStore<Preferences> by preferencesDataStore(
    name = "tv_launcher_settings",
    produceMigrations = { listOf(removeJellyfinCredentials) },
)

private object Keys {
    val style = stringPreferencesKey("icon_style")
    val appsThemeMode = stringPreferencesKey("apps_theme_mode")
    val preview = booleanPreferencesKey("show_preview")
    val nonTv = booleanPreferencesKey("show_non_tv")
    val pinned = stringPreferencesKey("pinned")
    val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
}

private const val SEP = "\n"

class TvSettingsStore(context: Context) {
    private val store = context.applicationContext.tvStore

    val settings: Flow<TvLauncherSettings> = store.data.map { p ->
        TvLauncherSettings(
            iconStyle = p[Keys.style]
                ?.let { runCatching { IconContainerStyle.valueOf(it) }.getOrNull() }
                ?: IconContainerStyle.ROUNDED_22,
            appsThemeMode = p[Keys.appsThemeMode]
                ?.let { runCatching { AppsThemeMode.valueOf(it) }.getOrNull() }
                ?: AppsThemeMode.AUTO,
            showContentPreview = p[Keys.preview] ?: true,
            showNonTvApps = p[Keys.nonTv] ?: false,
            pinnedPackages = p[Keys.pinned]?.split(SEP)?.filter { it.isNotBlank() } ?: emptyList(),
            tmdbApiKey = p[Keys.tmdbApiKey].orEmpty(),
        )
    }

    suspend fun setIconStyle(style: IconContainerStyle) = store.edit {
        if (it[Keys.style] != style.name) it[Keys.style] = style.name
    }
    suspend fun setAppsThemeMode(mode: AppsThemeMode) = store.edit {
        if (it[Keys.appsThemeMode] != mode.name) it[Keys.appsThemeMode] = mode.name
    }
    suspend fun setShowContentPreview(v: Boolean) = store.edit {
        if (it[Keys.preview] != v) it[Keys.preview] = v
    }
    suspend fun setShowNonTvApps(v: Boolean) = store.edit {
        if (it[Keys.nonTv] != v) it[Keys.nonTv] = v
    }

    suspend fun setTmdbApiKey(apiKey: String) = store.edit {
        val cleanKey = apiKey.trim()
        if (it[Keys.tmdbApiKey] != cleanKey) it[Keys.tmdbApiKey] = cleanKey
    }

    suspend fun togglePin(pkg: String) = store.edit { p ->
        val cur = p[Keys.pinned]?.split(SEP)?.filter { it.isNotBlank() } ?: emptyList()
        val next = if (pkg in cur) cur - pkg else cur + pkg
        p[Keys.pinned] = next.joinToString(SEP)
    }

    /** delta = -1 mueve a la izquierda, +1 a la derecha. Si aún no hay orden guardado, parte del orden visible actual. */
    suspend fun moveInOrder(pkg: String, delta: Int, visibleOrder: List<String>) = store.edit { p ->
        val existing = p[Keys.pinned]?.split(SEP)?.filter { it.isNotBlank() }.orEmpty()
        val base = if (existing.isEmpty() || pkg !in existing) {
            (existing + visibleOrder.filter { it !in existing }).toMutableList()
        } else {
            existing.toMutableList()
        }
        val i = base.indexOf(pkg)
        val j = i + delta
        if (i >= 0 && j in base.indices) {
            base[i] = base[j].also { base[j] = base[i] }
            p[Keys.pinned] = base.joinToString(SEP)
        }
    }

    suspend fun restore(s: TvLauncherSettings) = store.edit {
        if (it[Keys.style] != s.iconStyle.name) it[Keys.style] = s.iconStyle.name
        if (it[Keys.appsThemeMode] != s.appsThemeMode.name) it[Keys.appsThemeMode] = s.appsThemeMode.name
        if (it[Keys.preview] != s.showContentPreview) it[Keys.preview] = s.showContentPreview
        if (it[Keys.nonTv] != s.showNonTvApps) it[Keys.nonTv] = s.showNonTvApps
        val joinedPinned = s.pinnedPackages.joinToString(SEP)
        if (it[Keys.pinned] != joinedPinned) it[Keys.pinned] = joinedPinned
        if (it[Keys.tmdbApiKey] != s.tmdbApiKey) it[Keys.tmdbApiKey] = s.tmdbApiKey
    }
}
