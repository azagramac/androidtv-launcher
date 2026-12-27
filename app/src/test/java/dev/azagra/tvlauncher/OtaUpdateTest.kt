package dev.azagra.tvlauncher

import dev.azagra.tvlauncher.data.OtaReleaseInfo
import dev.azagra.tvlauncher.data.OtaReleaseSelector
import dev.azagra.tvlauncher.data.OtaVersion
import dev.azagra.tvlauncher.data.OtaVersionFileState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaUpdateTest {

    private fun release(
        tag: String,
        isPrerelease: Boolean = tag.contains('-'),
        apkUrl: String = "https://github.com/azagramac/androidtv-launcher/releases/download/$tag/app.apk",
    ): OtaReleaseInfo {
        val v = OtaVersion.parse(tag)!!
        return OtaReleaseInfo(
            tagName = tag,
            version = v,
            changelog = "Changes for $tag",
            apkUrl = apkUrl,
            apkName = "androidtv-launcher-$tag.apk",
            apkSizeBytes = 12_000_000L,
            isPrerelease = isPrerelease,
        )
    }

    @Test
    fun parsesVersionsAndComputesMonotonicVersionCode() {
        val v101 = OtaVersion.parse("1.0.1")!!
        val v110Dev1 = OtaVersion.parse("v1.1.0-develop.1")!!
        val v110Test3 = OtaVersion.parse("1.1.0-testing.3")!!
        val v110Dev4 = OtaVersion.parse("1.1.0-develop.4")!!
        val v110 = OtaVersion.parse("v1.1.0")!!
        val v111Dev1 = OtaVersion.parse("1.1.1-develop.1")!!

        assertEquals(1_000_199, v101.versionCode)
        assertEquals(1_010_001, v110Dev1.versionCode)
        assertEquals(1_010_003, v110Test3.versionCode)
        assertEquals(1_010_004, v110Dev4.versionCode)
        assertEquals(1_010_099, v110.versionCode)
        assertEquals(1_010_101, v111Dev1.versionCode)

        assertFalse(v101.isPreRelease)
        assertTrue(v110Dev1.isPreRelease)
        assertTrue(v110Test3.isPreRelease)
        assertFalse(v110.isPreRelease)

        assertTrue(v101 < v110Dev1)
        assertTrue(v110Dev1 < v110Test3)
        assertTrue(v110Test3 < v110Dev4)
        assertTrue(v110Dev4 < v110)
        assertTrue(v110 < v111Dev1)
    }

    @Test
    fun stableChannelIgnoresPreReleasesAndNotifiesOnlyForNewerStable() {
        val installed = OtaVersion.parse("1.0.2")!!
        val releases = listOf(
            release("v1.1.0-develop.4", isPrerelease = true),
            release("v1.0.2", isPrerelease = false),
        )
        assertNull(OtaReleaseSelector.select(installed, installed.versionCode, releases))

        val withNewStable = releases + release("v1.1.0", isPrerelease = false)
        val selected = OtaReleaseSelector.select(installed, installed.versionCode, withNewStable)
        assertNotNull(selected)
        assertEquals("v1.1.0", selected!!.primaryUpdate.tagName)
        assertNull(selected.stableSwitchOption)
    }

    @Test
    fun preReleaseHidesStableSwitchWhenStableWouldDowngrade() {
        val installed = OtaVersion.parse("1.1.0-develop.4")!!
        val releases = listOf(
            release("v1.1.0-develop.5", isPrerelease = true),
            release("v1.0.1", isPrerelease = false), // versionCode 1000199 < 1010004 -> downgrade!
        )

        val selected = OtaReleaseSelector.select(installed, installed.versionCode, releases)
        assertNotNull(selected)
        assertEquals("v1.1.0-develop.5", selected!!.primaryUpdate.tagName)
        assertNull(selected.stableSwitchOption)
    }

    @Test
    fun preReleaseShowsStableSwitchWhenStableVersionCodeIsGreaterOrEqual() {
        val installed = OtaVersion.parse("1.1.0-develop.4")!!
        val releases = listOf(
            release("v1.1.0-develop.5", isPrerelease = true),
            release("v1.1.0", isPrerelease = false), // versionCode 1010099 >= 1010004 -> upgrade válido!
        )

        val selected = OtaReleaseSelector.select(installed, installed.versionCode, releases)
        assertNotNull(selected)
        assertEquals("v1.1.0-develop.5", selected!!.primaryUpdate.tagName)
        assertNotNull(selected.stableSwitchOption)
        assertEquals("v1.1.0", selected.stableSwitchOption!!.tagName)
    }

    @Test
    fun parseReleaseObjectSkipsDraftsAndPicksReleaseApk() {
        val draft = JSONObject().apply {
            put("draft", true)
            put("tag_name", "v1.1.0")
            put("assets", JSONArray())
        }
        assertNull(OtaReleaseSelector.parseReleaseObject(draft))

        val validJson = JSONObject().apply {
            put("draft", false)
            put("prerelease", true)
            put("tag_name", "v1.1.0-develop.5")
            put("body", "## What's Changed\n- Fix OTA")
            put(
                "assets",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("name", "androidtv-launcher-v1.1.0-5-develop.apk.sha256")
                            put("browser_download_url", "https://example.com/app.sha256")
                            put("size", 100L)
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("name", "androidtv-launcher-v1.1.0-5-develop.apk")
                            put("browser_download_url", "https://example.com/app.apk")
                            put("size", 14_500_000L)
                        },
                    )
                },
            )
        }
        val parsed = OtaReleaseSelector.parseReleaseObject(validJson)
        assertNotNull(parsed)
        assertEquals("androidtv-launcher-v1.1.0-5-develop.apk", parsed!!.apkName)
        assertEquals(1_010_005, parsed.version.versionCode)
        assertTrue(parsed.isPrerelease)
    }

    @Test
    fun versionFileStateRoundTripsEnforces48hDismissAndAvoidsRedundantNandWrites() {
        val t0 = 1_765_958_400_000L
        val state = OtaVersionFileState(
            installedVersion = "1.1.0-develop.4",
            checkedAtMs = t0,
            updateAvailable = true,
            remoteVersion = "v1.1.0-develop.5",
            dismissed = true,
            dismissedAtMs = t0,
        )
        assertEquals(state, OtaVersionFileState.parse(state.serialize()))

        // Dentro de 48 h para misma versión instalada y remota -> suprimido.
        assertFalse(
            OtaVersionFileState.shouldShowDialog(
                existing = state,
                installedVersion = "1.1.0-develop.4",
                remoteVersion = "v1.1.0-develop.5",
                nowMs = t0 + OtaVersionFileState.DISMISS_DURATION_MS - 1L,
            ),
        )
        // Al vencer 48 h -> vuelve a mostrarse.
        assertTrue(
            OtaVersionFileState.shouldShowDialog(
                existing = state,
                installedVersion = "1.1.0-develop.4",
                remoteVersion = "v1.1.0-develop.5",
                nowMs = t0 + OtaVersionFileState.DISMISS_DURATION_MS,
            ),
        )
        // Si sale una remote_version superior -> se muestra aunque no hayan pasado 48 h.
        assertTrue(
            OtaVersionFileState.shouldShowDialog(
                existing = state,
                installedVersion = "1.1.0-develop.4",
                remoteVersion = "v1.1.0-develop.6",
                nowMs = t0 + 60_000L,
            ),
        )
        // Si cambia installed_version -> se muestra.
        assertTrue(
            OtaVersionFileState.shouldShowDialog(
                existing = state,
                installedVersion = "1.1.0-develop.3",
                remoteVersion = "v1.1.0-develop.5",
                nowMs = t0 + 60_000L,
            ),
        )

        // Cero escrituras en NAND si solo cambia checked_at_ms.
        val onlyCheckTimeChanged = state.copy(checkedAtMs = t0 + 3_600_000L)
        assertFalse(OtaVersionFileState.hasSignificantChange(state, onlyCheckTimeChanged))
        // Sí escribe cuando cambia remote_version o dismissed.
        assertTrue(OtaVersionFileState.hasSignificantChange(state, state.copy(remoteVersion = "v1.1.0-develop.6")))
        assertTrue(OtaVersionFileState.hasSignificantChange(state, state.copy(dismissed = false)))
    }

    @Test
    fun unifiedDevelopTagWithoutBuildNumberWorksSafelyWithOta() {
        val v113 = OtaVersion.parse("v1.1.3")!!
        val v114Dev = OtaVersion.parse("v1.1.4-develop")!!
        val v114Stable = OtaVersion.parse("v1.1.4")!!
        val v115Dev = OtaVersion.parse("v1.1.5-develop")!!

        assertEquals(1_010_399, v113.versionCode)
        assertEquals(1_010_401, v114Dev.versionCode)
        assertEquals(1_010_499, v114Stable.versionCode)
        assertEquals(1_010_501, v115Dev.versionCode)

        assertTrue(v114Dev.isPreRelease)
        assertTrue(v113 < v114Dev)
        assertTrue(v114Dev < v114Stable)
        assertTrue(v114Stable < v115Dev)

        // Usuario en v1.1.4-develop recibe actualización a v1.1.4 estable sin downgrade.
        val upgradeToStable = OtaReleaseSelector.select(
            installed = v114Dev,
            installedVersionCode = v114Dev.versionCode,
            releases = listOf(release("v1.1.4-develop", isPrerelease = true), release("v1.1.4", isPrerelease = false)),
        )
        assertNotNull(upgradeToStable)
        assertEquals("v1.1.4", upgradeToStable!!.primaryUpdate.tagName)

        // Usuario en v1.1.4-develop recibe v1.1.5-develop y mantiene opción de saltar a v1.1.4 estable.
        val upgradeToNextDev = OtaReleaseSelector.select(
            installed = v114Dev,
            installedVersionCode = v114Dev.versionCode,
            releases = listOf(
                release("v1.1.5-develop", isPrerelease = true),
                release("v1.1.4", isPrerelease = false),
            ),
        )
        assertNotNull(upgradeToNextDev)
        assertEquals("v1.1.5-develop", upgradeToNextDev!!.primaryUpdate.tagName)
        assertEquals("v1.1.4", upgradeToNextDev.stableSwitchOption!!.tagName)

        // Usuario en estable v1.1.3 ignora v1.1.4-develop.
        assertNull(
            OtaReleaseSelector.select(
                installed = v113,
                installedVersionCode = v113.versionCode,
                releases = listOf(release("v1.1.4-develop", isPrerelease = true), release("v1.1.3", isPrerelease = false)),
            ),
        )

        // Usuario en estable v1.1.4 recibe actualización a v1.1.5 estable.
        val v115Stable = OtaVersion.parse("v1.1.5")!!
        assertEquals(1_010_599, v115Stable.versionCode)
        val upgrade114To115 = OtaReleaseSelector.select(
            installed = v114Stable,
            installedVersionCode = v114Stable.versionCode,
            releases = listOf(release("v1.1.4", isPrerelease = false), release("v1.1.5", isPrerelease = false)),
        )
        assertNotNull(upgrade114To115)
        assertEquals("v1.1.5", upgrade114To115!!.primaryUpdate.tagName)
    }
}
