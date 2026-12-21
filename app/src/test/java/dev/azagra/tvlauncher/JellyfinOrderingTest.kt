package dev.azagra.tvlauncher

import androidx.tvprovider.media.tv.TvContractCompat
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.data.TvPreviewRepository
import dev.azagra.tvlauncher.data.TvPreviewRepository.Companion.JellyfinCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinOrderingTest {

    private fun item(
        id: String,
        title: String,
        poster: String? = "content://jellyfin/poster/$id",
        progress: Float? = null,
    ) = PreviewMediaItem(
        id = id,
        packageName = "org.jellyfin.androidtv",
        title = title,
        subtitle = "2026",
        backdropUrl = "",
        posterUrl = poster,
        deepLinkUri = null,
        playbackProgress = progress,
    )

    @Test
    fun moviesAlwaysRankAheadOfSeriesIncludingWatchNext() {
        val staleWatchNextSeries = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_SERIES,
            isWatchNext = true,
            hasProgress = false,
            weight = 100,
            id = 500L,
            engagementTimeMs = 9_999L,
            item = item("wn-500", "Old Unplayed Series"),
        )
        val inProgressWatchNextEpisode = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE,
            isWatchNext = true,
            hasProgress = true,
            weight = 10,
            id = 200L,
            engagementTimeMs = 5_000L,
            item = item("wn-200", "Active Episode", progress = 0.45f),
        )
        val staleWatchNextEpisode = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE,
            isWatchNext = true,
            hasProgress = false,
            weight = 90,
            id = 450L,
            engagementTimeMs = 9_000L,
            item = item("wn-450", "Unplayed WatchNext Episode"),
        )
        val previewSeries = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_SERIES,
            isWatchNext = false,
            hasProgress = false,
            weight = 80,
            id = 300L,
            engagementTimeMs = 0L,
            item = item("pr-300", "Latest Series"),
        )
        val previewSeason = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_SEASON,
            isWatchNext = false,
            hasProgress = false,
            weight = 70,
            id = 280L,
            engagementTimeMs = 0L,
            item = item("pr-280", "Latest Season"),
        )
        val previewEpisode = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE,
            isWatchNext = false,
            hasProgress = false,
            weight = 60,
            id = 260L,
            engagementTimeMs = 0L,
            item = item("pr-260", "Latest Episode"),
        )
        val olderMovie = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
            isWatchNext = false,
            hasProgress = false,
            weight = 5,
            id = 25L,
            engagementTimeMs = 0L,
            item = item("pr-25", "Older Movie"),
        )
        val newerMovie = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
            isWatchNext = false,
            hasProgress = false,
            weight = 5,
            id = 10L,
            engagementTimeMs = 0L,
            item = item("pr-10", "Newer Movie"),
        )
        val inProgressMovie = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
            isWatchNext = true,
            hasProgress = true,
            weight = 0,
            id = 1L,
            engagementTimeMs = 8_000L,
            item = item("wn-1", "Watching Movie", progress = 0.30f),
        )
        val musicItem = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_TRACK,
            isWatchNext = false,
            hasProgress = false,
            weight = 999,
            id = 999L,
            engagementTimeMs = 0L,
            item = item("pr-999", "Music Track"),
        )

        val ordered = TvPreviewRepository.sortJellyfinCandidates(
            listOf(
                staleWatchNextSeries,
                staleWatchNextEpisode,
                previewEpisode,
                previewSeason,
                previewSeries,
                olderMovie,
                musicItem,
                inProgressWatchNextEpisode,
                newerMovie,
                inProgressMovie,
            ),
        )

        // Películas primero (WatchNext con progreso -> más reciente por weight/_ID),
        // luego bloque de series/temporadas/episodios (WatchNext con progreso -> PreviewPrograms);
        // WatchNext de series/episodios sin progreso y música descartados.
        assertEquals(
            listOf(
                "Watching Movie",
                "Newer Movie",
                "Older Movie",
                "Active Episode",
                "Latest Series",
                "Latest Season",
                "Latest Episode",
            ),
            ordered.map { it.title },
        )
    }

    @Test
    fun deduplicatesByDeepLinkKeepingHighestPriorityCandidate() {
        val previewMovie = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
            isWatchNext = false,
            hasProgress = false,
            weight = 10,
            id = 50L,
            engagementTimeMs = 0L,
            item = item("pr-50", "Dune (Preview)"),
            dedupeKey = "intent://jellyfin/item/42",
        )
        val watchNextMovie = JellyfinCandidate(
            programType = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
            isWatchNext = true,
            hasProgress = true,
            weight = 0,
            id = 12L,
            engagementTimeMs = 7_000L,
            item = item("wn-12", "Dune (Continue Watching)", progress = 0.6f),
            dedupeKey = "intent://jellyfin/item/42",
        )

        val ordered = TvPreviewRepository.sortJellyfinCandidates(listOf(previewMovie, watchNextMovie))
        assertEquals(1, ordered.size)
        assertEquals("Dune (Continue Watching)", ordered.first().title)
    }

    @Test
    fun samePreviewListDetectsRealChangesSilently() {
        val a = listOf(item("pr-1", "Movie A"), item("pr-2", "Movie B"))
        val identical = listOf(item("pr-1", "Movie A"), item("pr-2", "Movie B"))
        val changedOrder = listOf(item("pr-2", "Movie B"), item("pr-1", "Movie A"))
        val changedProgress = listOf(item("pr-1", "Movie A", progress = 0.5f), item("pr-2", "Movie B"))

        assertTrue(TvPreviewRepository.samePreviewList(a, identical))
        assertFalse(TvPreviewRepository.samePreviewList(a, changedOrder))
        assertFalse(TvPreviewRepository.samePreviewList(a, changedProgress))
    }

    @Test
    fun normalizesJellyfinUrlsWithProtocolAndDefaultPort() {
        assertEquals("http://jellyfin.local:8096", TvPreviewRepository.normalizeJellyfinBaseUrl("jellyfin.local"))
        assertEquals("http://jellyfin.local:8096", TvPreviewRepository.normalizeJellyfinBaseUrl("http://jellyfin.local"))
        assertEquals("https://jellyfin.local:8096", TvPreviewRepository.normalizeJellyfinBaseUrl("https://jellyfin.local/"))
        assertEquals("http://10.20.1.10:8096", TvPreviewRepository.normalizeJellyfinBaseUrl("10.20.1.10:8096"))
        assertEquals("https://nas.example:8920", TvPreviewRepository.normalizeJellyfinBaseUrl("https://nas.example:8920/web/#/home"))
        assertEquals("http://[::1]:8096", TvPreviewRepository.normalizeJellyfinBaseUrl("[::1]"))
        assertEquals("https://[::1]:8443", TvPreviewRepository.normalizeJellyfinBaseUrl("https://[::1]:8443/"))
        assertEquals("", TvPreviewRepository.normalizeJellyfinBaseUrl("   "))
    }
}
