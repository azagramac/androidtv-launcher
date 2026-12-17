package dev.azagra.tvlauncher

import android.content.ComponentCallbacks2
import dev.azagra.tvlauncher.data.AppsThemeMode
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.SolarSchedule
import dev.azagra.tvlauncher.data.TvBackupManager
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.data.TvPreviewRepository
import dev.azagra.tvlauncher.data.rssiToLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SettingsAndSignalTest {

    @Test
    fun backupRoundTripKeepsEverything() {
        val s = TvLauncherSettings(
            iconStyle = IconContainerStyle.SQUIRCLE_28,
            appsThemeMode = AppsThemeMode.LIGHT,
            showContentPreview = false,
            showNonTvApps = true,
            pinnedPackages = listOf("org.jellyfin.androidtv", "org.xbmc.kodi"),
        )
        assertEquals(s, TvBackupManager.decode(TvBackupManager.encode(s)))

        // Compatibilidad hacia atrás con backups v1 previos que no incluían appsThemeMode:
        val legacyJson = """{"app":"dev.azagra.tvlauncher","version":1,"iconStyle":"ROUNDED_22","pinned":[]}"""
        assertEquals(AppsThemeMode.AUTO, TvBackupManager.decode(legacyJson)?.appsThemeMode)
    }

    @Test
    fun backupRejectsCorruptOrForeignJson() {
        assertNull(TvBackupManager.decode("not json"))
        assertNull(TvBackupManager.decode("""{"app":"other.app","version":1}"""))
        assertNull(TvBackupManager.decode("""{"app":"dev.azagra.tvlauncher","version":99,"iconStyle":"ROUNDED_22","pinned":[]}"""))
        assertNull(TvBackupManager.decode("""{"app":"dev.azagra.tvlauncher","version":1,"iconStyle":"NOPE","pinned":[]}"""))
    }

    @Test
    fun rssiMapsToFiveLevels() {
        assertEquals(4, rssiToLevel(-40))
        assertEquals(3, rssiToLevel(-60))
        assertEquals(2, rssiToLevel(-70))
        assertEquals(1, rssiToLevel(-80))
        assertEquals(0, rssiToLevel(-95))
    }

    @Test
    @Suppress("DEPRECATION")
    fun memoryTrimPolicyProtectsVisibleHome() {
        assertFalse(MemoryTrimPolicy.shouldRelease(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, homeVisible = true))
        assertFalse(MemoryTrimPolicy.shouldRelease(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, homeVisible = true))
        assertTrue(MemoryTrimPolicy.shouldRelease(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, homeVisible = false))
        assertTrue(MemoryTrimPolicy.shouldRelease(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, homeVisible = false))
        assertFalse(MemoryTrimPolicy.shouldRelease(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, homeVisible = false))
    }

    @Test
    fun solarScheduleTracksSunriseAndSunsetBySeason() {
        val madrid = TimeZone.getTimeZone("Europe/Madrid")
        fun ts(monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long =
            Calendar.getInstance(madrid).apply {
                set(2026, monthZeroBased, day, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        // Diciembre en Madrid: amanecer ~08:30, anochecer ~17:50
        assertTrue(SolarSchedule.isNightAt(ts(Calendar.DECEMBER, 15, 6, 30), madrid))
        assertFalse(SolarSchedule.isNightAt(ts(Calendar.DECEMBER, 15, 13, 0), madrid))
        assertTrue(SolarSchedule.isNightAt(ts(Calendar.DECEMBER, 15, 19, 30), madrid))

        // Junio en Madrid (CEST): a las 20:30 sigue siendo pleno día (ocaso ~21:48)
        assertFalse(SolarSchedule.isNightAt(ts(Calendar.JUNE, 21, 20, 30), madrid))
        assertTrue(SolarSchedule.isNightAt(ts(Calendar.JUNE, 21, 23, 0), madrid))

        // Resolución de modo automático vs manual
        assertTrue(SolarSchedule.resolveAppsDarkMode(AppsThemeMode.AUTO, isNight = true))
        assertFalse(SolarSchedule.resolveAppsDarkMode(AppsThemeMode.AUTO, isNight = false))
        assertTrue(SolarSchedule.resolveAppsDarkMode(AppsThemeMode.DARK, isNight = false))
        assertFalse(SolarSchedule.resolveAppsDarkMode(AppsThemeMode.LIGHT, isNight = true))
    }

    @Test
    fun catalogSixHourRamTtlExpiresAtExactThreshold() {
        val ttl = TvPreviewRepository.RAM_CATALOG_TTL_MS
        assertEquals(6 * 60 * 60 * 1000L, ttl)
        assertFalse(TvPreviewRepository.isCatalogAgeExpired(loadedAtElapsedMs = null, nowElapsedMs = ttl * 2))
        assertFalse(TvPreviewRepository.isCatalogAgeExpired(loadedAtElapsedMs = 1_000L, nowElapsedMs = 1_000L + ttl - 1L))
        assertTrue(TvPreviewRepository.isCatalogAgeExpired(loadedAtElapsedMs = 1_000L, nowElapsedMs = 1_000L + ttl))
    }
}
