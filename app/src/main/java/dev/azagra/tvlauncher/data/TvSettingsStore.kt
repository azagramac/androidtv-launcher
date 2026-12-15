package dev.azagra.tvlauncher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.tvStore: DataStore<Preferences> by preferencesDataStore("tv_launcher_settings")

private object Keys {
    val style = stringPreferencesKey("icon_style")
    val appsThemeMode = stringPreferencesKey("apps_theme_mode")
    val preview = booleanPreferencesKey("show_preview")
    val nonTv = booleanPreferencesKey("show_non_tv")
    val pinned = stringPreferencesKey("pinned")
    val jellyfinUrl = stringPreferencesKey("jellyfin_url")
    val jellyfinApiKey = stringPreferencesKey("jellyfin_api_key")
    val jellyfinUserId = stringPreferencesKey("jellyfin_user_id")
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
            jellyfinUrl = p[Keys.jellyfinUrl].orEmpty(),
            jellyfinApiKey = p[Keys.jellyfinApiKey].orEmpty(),
            jellyfinUserId = p[Keys.jellyfinUserId].orEmpty(),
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

    suspend fun setJellyfinConfig(url: String, apiKey: String, userId: String) = store.edit {
        val cleanUrl = url.trim().trimEnd('/')
        val cleanKey = apiKey.trim()
        val cleanUser = userId.trim()
        if (it[Keys.jellyfinUrl] != cleanUrl) it[Keys.jellyfinUrl] = cleanUrl
        if (it[Keys.jellyfinApiKey] != cleanKey) it[Keys.jellyfinApiKey] = cleanKey
        if (it[Keys.jellyfinUserId] != cleanUser) it[Keys.jellyfinUserId] = cleanUser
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
        if (it[Keys.jellyfinUrl] != s.jellyfinUrl) it[Keys.jellyfinUrl] = s.jellyfinUrl
        if (it[Keys.jellyfinApiKey] != s.jellyfinApiKey) it[Keys.jellyfinApiKey] = s.jellyfinApiKey
        if (it[Keys.jellyfinUserId] != s.jellyfinUserId) it[Keys.jellyfinUserId] = s.jellyfinUserId
        if (it[Keys.tmdbApiKey] != s.tmdbApiKey) it[Keys.tmdbApiKey] = s.tmdbApiKey
    }
}
