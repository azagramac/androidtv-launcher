package dev.azagra.tvlauncher

import dev.azagra.tvlauncher.data.TmdbCatalogRepository
import dev.azagra.tvlauncher.ui.components.resolveWallpaperProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperProfileTest {

    @Test
    fun selects720pForHdFullHdAndQhdSurfaces() {
        for ((w, h) in listOf(1280 to 720, 1920 to 1080, 2560 to 1440)) {
            val p = resolveWallpaperProfile(w, h)
            assertEquals(1280, p.bakeW)
            assertEquals(720, p.bakeH)
            assertFalse(p.preferOriginalTmdb)
            assertEquals("hd-720", p.tier)
        }
    }

    @Test
    fun selects1080pAndOriginalTmdbForReal4kSurface() {
        val p = resolveWallpaperProfile(3840, 2160)
        assertEquals(1920, p.bakeW)
        assertEquals(1080, p.bakeH)
        assertTrue(p.preferOriginalTmdb)
        assertEquals("4k-1080", p.tier)
    }

    @Test
    fun upgradesOnlyTmdbBackdropUrlsKeepingOthersIntact() {
        val tmdbUrl = "https://image.tmdb.org/t/p/w780/abc123.jpg"
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/abc123.jpg",
            TmdbCatalogRepository.resolveWallpaperUrl(tmdbUrl, preferOriginal = false),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/abc123.jpg",
            TmdbCatalogRepository.resolveWallpaperUrl(tmdbUrl, preferOriginal = true),
        )
        val jellyfinUrl = "http://10.20.1.10:8096/Items/1/Images/Backdrop?maxWidth=480"
        assertEquals(
            jellyfinUrl,
            TmdbCatalogRepository.resolveWallpaperUrl(jellyfinUrl, preferOriginal = true),
        )
    }
}
