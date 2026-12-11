package dev.azagra.tvlauncher

import android.content.ComponentCallbacks2
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvBackupManager
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.data.rssiToLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAndSignalTest {

    @Test
    fun backupRoundTripKeepsEverything() {
        val s = TvLauncherSettings(
            iconStyle = IconContainerStyle.SQUIRCLE_28,
            showContentPreview = false,
            showNonTvApps = true,
            pinnedPackages = listOf("org.jellyfin.androidtv", "org.xbmc.kodi"),
        )
        assertEquals(s, TvBackupManager.decode(TvBackupManager.encode(s)))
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
}
